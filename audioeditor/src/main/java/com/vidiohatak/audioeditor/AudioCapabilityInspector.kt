package com.vidiohatak.audioeditor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.vidiohatak.domain.AudioFormatCapability
import com.vidiohatak.domain.AudioOutputFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

data class DecodedPcmAudio(
    val samplesStereo: ShortArray,
    val sampleRate: Int,
    val durationMs: Long
) {
    val frameCount: Int get() = samplesStereo.size / 2
}

object AudioCapabilityInspector {

    val MP3_TARGET_BITRATES = listOf(96, 128, 160, 192, 256, 320)

    fun inspectSupportedFormats(): List<AudioFormatCapability> {
        val encoders = runCatching {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }
        }.getOrDefault(emptyList())

        val mp3Encoder = encoders.firstOrNull { info ->
            info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_MPEG, ignoreCase = true) }
        }
        val flacEncoder = encoders.firstOrNull { info ->
            info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_FLAC, ignoreCase = true) }
        }
        val aacEncoder = encoders.firstOrNull { info ->
            info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_AUDIO_AAC, ignoreCase = true) }
        }

        val mp3Bitrates = if (mp3Encoder != null) {
            val range = runCatching {
                mp3Encoder.getCapabilitiesForType(MediaFormat.MIMETYPE_AUDIO_MPEG).audioCapabilities?.bitrateRange
            }.getOrNull()
            if (range != null) {
                MP3_TARGET_BITRATES.filter { range.contains(it * 1000) }
            } else MP3_TARGET_BITRATES
        } else emptyList()

        return listOf(
            AudioFormatCapability(
                format = AudioOutputFormat.M4A,
                supported = aacEncoder != null,
                supportedBitratesKbps = listOf(96, 128, 160, 192, 256, 320),
                statusNoteAr = if (aacEncoder != null) "يدعم الصورة والبيانات الوصفية" else "غير مدعوم"
            ),
            AudioFormatCapability(
                format = AudioOutputFormat.AAC,
                supported = aacEncoder != null,
                supportedBitratesKbps = listOf(96, 128, 160, 192, 256, 320),
                statusNoteAr = if (aacEncoder != null) "بث ADTS مباشر" else "غير مدعوم"
            ),
            AudioFormatCapability(
                format = AudioOutputFormat.WAV,
                supported = true,
                supportedBitratesKbps = emptyList(),
                statusNoteAr = "PCM غير مضغوط + بيانات وصفية"
            ),
            AudioFormatCapability(
                format = AudioOutputFormat.MP3,
                supported = mp3Encoder != null && mp3Bitrates.isNotEmpty(),
                supportedBitratesKbps = mp3Bitrates,
                statusNoteAr = if (mp3Encoder != null && mp3Bitrates.isNotEmpty()) {
                    "ترميز MP3 بالنظام (${mp3Bitrates.joinToString("/")})"
                } else {
                    "مرمّز MP3 غير متوفر في MediaCodec على هذا الجهاز"
                }
            ),
            AudioFormatCapability(
                format = AudioOutputFormat.FLAC,
                supported = flacEncoder != null,
                supportedBitratesKbps = emptyList(),
                statusNoteAr = if (flacEncoder != null) "ترميز FLAC بدون فقد مدعوم" else "مرمّز FLAC غير متوفر على هذا الجهاز"
            )
        )
    }

    suspend fun decodeToStereoPcm(
        context: Context,
        sourceUri: Uri,
        trimStartMs: Long = 0L,
        trimEndMs: Long? = null,
        targetSampleRate: Int = 44_100
    ): DecodedPcmAudio = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, sourceUri, null)
            var trackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            require(trackIndex >= 0 && inputFormat != null) { "الملف لا يحتوي على مسار صوتي" }

            extractor.selectTrack(trackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("تنسيق المسار الصوتي غير معروف")
            var srcSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 192_000)
            } else {
                targetSampleRate
            }
            var srcChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else {
                2
            }

            if (trimStartMs > 0L) {
                extractor.seekTo(trimStartMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            val pcmOut = ByteArrayOutputStream(256 * 1024)
            val maxPcmBytes = 96 * 1024 * 1024
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var idleLoops = 0
            val startUs = trimStartMs * 1000L
            val endUs = trimEndMs?.times(1000L)

            while (!outputDone && idleLoops < 400) {
                coroutineContext.ensureActive()
                var madeProgress = false

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val pts = extractor.sampleTime
                            if (sampleSize < 0 || (endUs != null && pts > endUs + 50_000L)) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                            madeProgress = true
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val outFmt = codec.outputFormat
                    if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 192_000)
                    }
                    if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                    }
                    madeProgress = true
                } else if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0) {
                        val pts = info.presentationTimeUs
                        val withinStart = pts >= startUs - 20_000L
                        val withinEnd = endUs == null || pts <= endUs
                        if (withinStart && withinEnd) {
                            if (pcmOut.size() + info.size <= maxPcmBytes) {
                                val chunk = ByteArray(info.size)
                                outBuf.position(info.offset)
                                outBuf.get(chunk)
                                pcmOut.write(chunk)
                            } else {
                                outputDone = true
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                    madeProgress = true
                }

                if (madeProgress) idleLoops = 0 else idleLoops++
            }

            val rawBytes = pcmOut.toByteArray()
            val shortBuf = java.nio.ByteBuffer.wrap(rawBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            val rawShorts = ShortArray(shortBuf.remaining())
            shortBuf.get(rawShorts)

            val stereo = toStereoShorts(rawShorts, srcChannels)
            val resampled = if (srcSampleRate != targetSampleRate && srcSampleRate > 0) {
                resampleStereoLinear(stereo, srcSampleRate, targetSampleRate)
            } else stereo

            val durMs = ((resampled.size / 2L) * 1000L) / targetSampleRate.toLong()
            DecodedPcmAudio(resampled, targetSampleRate, durMs)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    fun toStereoShorts(input: ShortArray, channels: Int): ShortArray {
        if (channels == 2) return input
        if (channels <= 1) {
            val out = ShortArray(input.size * 2)
            for (i in input.indices) {
                val s = input[i]
                out[i * 2] = s
                out[i * 2 + 1] = s
            }
            return out
        }
        val frames = input.size / channels
        val out = ShortArray(frames * 2)
        for (f in 0 until frames) {
            out[f * 2] = input[f * channels]
            out[f * 2 + 1] = input[f * channels + 1]
        }
        return out
    }

    fun resampleStereoLinear(input: ShortArray, srcRate: Int, dstRate: Int): ShortArray {
        val srcFrames = input.size / 2
        if (srcFrames <= 1 || srcRate == dstRate || srcRate <= 0 || dstRate <= 0) return input
        val dstFrames = ((srcFrames.toDouble() * dstRate) / srcRate).roundToInt().coerceAtLeast(1)
        val out = ShortArray(dstFrames * 2)
        val ratio = (srcFrames - 1).toDouble() / (dstFrames - 1).coerceAtLeast(1).toDouble()
        for (i in 0 until dstFrames) {
            val pos = i * ratio
            val idx0 = pos.toInt().coerceIn(0, srcFrames - 1)
            val idx1 = (idx0 + 1).coerceAtMost(srcFrames - 1)
            val frac = (pos - idx0).toFloat()
            val l0 = input[idx0 * 2].toFloat()
            val l1 = input[idx1 * 2].toFloat()
            val r0 = input[idx0 * 2 + 1].toFloat()
            val r1 = input[idx1 * 2 + 1].toFloat()
            out[i * 2] = (l0 + (l1 - l0) * frac).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            out[i * 2 + 1] = (r0 + (r1 - r0) * frac).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }
}
