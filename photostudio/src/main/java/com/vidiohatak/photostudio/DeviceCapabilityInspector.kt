package com.vidiohatak.photostudio

import android.media.MediaCodecList
import android.media.MediaFormat
import com.vidiohatak.domain.SlideshowResolution
import com.vidiohatak.domain.VideoAspectPreset
import kotlin.math.roundToInt

data class ResolutionSupportInfo(
    val resolution: SlideshowResolution,
    val supported: Boolean,
    val widthPx: Int,
    val heightPx: Int
)

object DeviceCapabilityInspector {

    fun inspectSupportedResolutions(aspectPreset: VideoAspectPreset): List<ResolutionSupportInfo> {
        val ratio = aspectPreset.ratio ?: (9f / 16f)
        val avcEncoders = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info ->
                    info.isEncoder && info.supportedTypes.any {
                        it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) ||
                            it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true)
                    }
                }
        }.getOrDefault(emptyList())

        return SlideshowResolution.entries.map { res ->
            val (w, h) = resolveDimensions(res, ratio)
            val isSupported = if (res == SlideshowResolution.RES_720P || res == SlideshowResolution.RES_1080P) {
                if (avcEncoders.isEmpty()) true
                else avcEncoders.any { info ->
                    info.supportedTypes.any { mime ->
                        runCatching {
                            info.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(w, h) == true ||
                                info.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(h, w) == true
                        }.getOrDefault(false)
                    }
                }
            } else {
                avcEncoders.any { info ->
                    info.supportedTypes.any { mime ->
                        runCatching {
                            info.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(w, h) == true ||
                                info.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(h, w) == true
                        }.getOrDefault(false)
                    }
                }
            }
            ResolutionSupportInfo(resolution = res, supported = isSupported, widthPx = w, heightPx = h)
        }
    }

    fun resolveDimensions(resolution: SlideshowResolution, ratio: Float): Pair<Int, Int> {
        val shortOrBaseH = resolution.heightPx
        val w: Int
        val h: Int
        if (ratio >= 1f) {
            h = even(shortOrBaseH)
            w = even((shortOrBaseH * ratio).roundToInt())
        } else {
            w = even(shortOrBaseH)
            h = even((shortOrBaseH / ratio).roundToInt())
        }
        return w to h
    }

    fun estimateExportSizeBytes(
        durationMs: Long,
        resolution: SlideshowResolution,
        hasAudio: Boolean
    ): Long {
        if (durationMs <= 0L) return 0L
        val seconds = durationMs / 1000.0
        val audioBps = if (hasAudio) 128_000.0 else 0.0
        val totalBps = resolution.bitrateBps.toDouble() + audioBps
        return ((totalBps * seconds) / 8.0).toLong().coerceAtLeast(16_384L)
    }

    private fun even(v: Int): Int = if (v % 2 == 0) v else v + 1
}
