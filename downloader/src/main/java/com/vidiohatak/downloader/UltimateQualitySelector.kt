package com.vidiohatak.downloader

import com.vidiohatak.domain.MediaAudioOption
import com.vidiohatak.domain.MediaQualityOption
import com.vidiohatak.domain.QualityPreset
import kotlin.math.abs

object UltimateQualitySelector {

    fun selectQuality(
        options: List<MediaQualityOption>,
        preset: QualityPreset,
        manualOptionId: String? = null
    ): MediaQualityOption? {
        if (options.isEmpty()) return null
        return when (preset) {
            QualityPreset.MANUAL -> {
                manualOptionId?.let { id -> options.firstOrNull { it.id == id } } ?: options.first()
            }
            QualityPreset.HIGHEST -> {
                options.maxWithOrNull(
                    compareBy<MediaQualityOption> { it.height ?: 0 }
                        .thenBy { it.fps ?: 0f }
                        .thenBy { it.bitrateBps ?: 0L }
                        .thenBy { it.expectedSizeBytes ?: 0L }
                )
            }
            QualityPreset.SMALLEST -> {
                options.minWithOrNull(
                    compareBy<MediaQualityOption> { it.expectedSizeBytes ?: Long.MAX_VALUE }
                        .thenBy { it.bitrateBps ?: Long.MAX_VALUE }
                        .thenBy { it.height ?: Int.MAX_VALUE }
                )
            }
            QualityPreset.BALANCED -> {
                val targetHeight = 720
                options.minWithOrNull(
                    compareBy<MediaQualityOption> { !(it.hasAudio && it.hasVideo) }
                        .thenBy {
                            val h = it.height ?: targetHeight
                            abs(h - targetHeight)
                        }
                        .thenByDescending { it.height ?: 0 }
                        .thenByDescending { it.fps ?: 0f }
                )
            }
            QualityPreset.MOBILE_OPTIMIZED -> {
                val under1080 = options.filter { (it.height ?: 720) <= 1080 && (it.fps ?: 60f) <= 60f }
                val pool = under1080.ifEmpty { options }
                pool.maxWithOrNull(
                    compareBy<MediaQualityOption> { it.hasAudio }
                        .thenBy { it.height ?: 0 }
                        .thenBy { it.bitrateBps ?: 0L }
                )
            }
            QualityPreset.DATA_SAVER -> {
                val lowCap = options.filter { it.height?.let { h -> h <= 480 } == true }
                if (lowCap.isNotEmpty()) {
                    lowCap.maxWithOrNull(
                        compareBy<MediaQualityOption> { it.height ?: 0 }
                            .thenBy { it.hasAudio }
                    )
                } else {
                    selectQuality(options, QualityPreset.SMALLEST)
                }
            }
            QualityPreset.BEST_AV -> {
                val withAudio = options.filter { it.hasVideo && (it.hasAudio || !it.audioUrl.isNullOrBlank()) }
                val pool = withAudio.ifEmpty { options }
                pool.maxWithOrNull(
                    compareBy<MediaQualityOption> { it.height ?: 0 }
                        .thenBy { it.fps ?: 0f }
                        .thenBy { it.bitrateBps ?: 0L }
                )
            }
        }
    }

    fun attachAudioOption(
        quality: MediaQualityOption,
        audioOption: MediaAudioOption?
    ): MediaQualityOption {
        if (audioOption == null) return quality
        val audioUrl = audioOption.url
        if (audioUrl.isNullOrBlank() || audioUrl == quality.videoUrl) {
            return quality.copy(
                hasAudio = true,
                audioInfo = audioOption.label
            )
        }
        return quality.copy(
            audioUrl = audioUrl,
            audioInfo = "صوت منفصل + دمج: ${audioOption.label}",
            hasAudio = true,
            requiresMuxing = true
        )
    }
}
