package com.vidiohatak.audioeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AudioMetadataConfig
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.VideoToAudioJobSpec
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder

class AudioFormatExporter(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    suspend fun exportStereoPcm(
        stereoPcm: ShortArray,
        sampleRate: Int,
        format: AudioOutputFormat,
        bitrateKbps: Int = 192,
        outputPrefix: String = "audio_studio",
        metadata: AudioMetadataConfig = AudioMetadataConfig()
    ): AppResult<File> = withContext(Dispatchers.IO) {
        val outFile = storageManager.createExportFile(outputPrefix, format.extension)
        try {
            when (format) {
                AudioOutputFormat.WAV -> {
                    WavAndMetadataWriter.writeWavFile(outFile, stereoPcm, sampleRate, metadata)
                    AppResult.Success(outFile)
                }
                AudioOutputFormat.M4A -> {
                    encodeAacToM4a(stereoPcm, sampleRate, bitrateKbps * 1000, outFile)
                    val coverJpeg = metadata.coverArtUri?.let { loadScaledJpegBytes(Uri.parse(it)) }
                    runCatching { Mp4MetadataInjector.injectMetadataAndCover(outFile, metadata, coverJpeg) }
                    AppResult.Success(outFile)
                }
                AudioOutputFormat.AAC -> {
                    encodeAacToAdts(stereoPcm, sampleRate, bitrateKbps * 1000, outFile)
                    AppResult.Success(outFile)
                }
                AudioOutputFormat.MP3 -> {
                    val cap = AudioCapabilityInspector.inspectSupportedFormats()
                        .firstOrNull { it.format == AudioOutputFormat.MP3 }
                    if (cap == null || !cap.supported) {
                        outFile.delete()
                        return@withContext AppResult.Error("مرمّز MP3 غير مدعوم في MediaCodec على هذا الجهاز. اختر M4A أو WAV.")
                    }
                    encodeRawCodecStream(
                        stereoPcm = stereoPcm,
                        sampleRate = sampleRate,
                        mime = MediaFormat.MIMETYPE_AUDIO_MPEG,
                        bitrateBps = bitrateKbps * 1000,
                        outFile = outFile
                    )
                    AppResult.Success(outFile)
                }
                AudioOutputFormat.FLAC -> {
                    val cap = AudioCapabilityInspector.inspectSupportedFormats()
                        .firstOrNull { it.format == AudioOutputFormat.FLAC }
                    if (cap == null || !cap.supported) {
                        outFile.delete()
                        return@withContext AppResult.Error("مرمّز FLAC غير مدعوم في MediaCodec على هذا الجهاز. اختر WAV للحفظ بدون فقد.")
                    }
                    encodeRawCodecStream(
                        stereoPcm = stereoPcm,
                        sampleRate = sampleRate,
                        mime = MediaFormat.MIMETYPE_AUDIO_FLAC,
                        bitrateBps = 0,
                        outFile = outFile
                    )
                    AppResult.Success(outFile)
                }
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            runCatching { outFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            AppResult.Error("فشل تصدير الملف الصوتي (${format.labelAr}): ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    suspend fun extractBatchFromMedia(
        spec: VideoToAudioJobSpec,
        onItemProgress: (index: Int, total: Int, title: String) -> Unit = { _, _, _ -> }
    ): AppResult<List<File>> = withContext(Dispatchers.IO) {
        if (spec.sourceUris.isEmpty()) {
            return@withContext AppResult.Error("اختر ملف فيديو أو صوت واحد على الأقل.")
        }
        val outputs = mutableListOf<File>()
        for ((idx, uriStr) in spec.sourceUris.withIndex()) {
            val uri = Uri.parse(uriStr)
            val label = uri.lastPathSegment?.substringAfterLast('/') ?: "clip_${idx + 1}"
            onItemProgress(idx + 1, spec.sourceUris.size, label)

            val decoded = runCatching {
                AudioCapabilityInspector.decodeToStereoPcm(
                    context = context,
                    sourceUri = uri,
                    trimStartMs = if (spec.extractFullAudio) 0L else spec.trimStartMs,
                    trimEndMs = if (spec.extractFullAudio) null else spec.trimEndMs,
                    targetSampleRate = 44_100
                )
            }.getOrElse { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                return@withContext AppResult.Error("تعذر فك الصوت من الملف ($label): ${err.localizedMessage ?: "صيغة غير مدعومة"}", err)
            }

            val prefix = if (spec.sourceUris.size > 1) "${spec.outputNamePrefix}_${idx + 1}" else spec.outputNamePrefix
            when (val res = exportStereoPcm(
                stereoPcm = decoded.samplesStereo,
                sampleRate = decoded.sampleRate,
                format = spec.format,
                bitrateKbps = spec.bitrateKbps,
                outputPrefix = prefix,
                metadata = spec.metadata
            )) {
                is AppResult.Success -> outputs.add(res.data)
                is AppResult.Error -> return@withContext res
            }
        }
        AppResult.Success(outputs)
    }

    private fun encodeAacToM4a(
        stereoPcm: ShortArray,
        sampleRate: Int,
        bitrateBps: Int,
        outFile: File
    ) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            val info = MediaCodec.BufferInfo()
            var muxerStarted = false
            var trackIndex = -1
            var sampleOffset = 0
            var inputDone = false
            var outputDone = false
            var idleLoops = 0
            val totalShorts = stereoPcm.size

            while (!outputDone && idleLoops < 400) {
                var progressed = false
                if (!inputDone) {
                    val inIdx = encoder.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = encoder.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            progressed = true
                            inBuf.clear()
                            val maxShorts = (inBuf.remaining() / 2).and(1.inv())
                            val remaining = totalShorts - sampleOffset
                            if (remaining <= 0) {
                                val ptsUs = (sampleOffset / 2L) * 1_000_000L / sampleRate
                                encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val count = minOf(maxShorts, remaining)
                                val ptsUs = (sampleOffset / 2L) * 1_000_000L / sampleRate
                                val bb = inBuf.order(ByteOrder.LITTLE_ENDIAN)
                                for (i in 0 until count) bb.putShort(stereoPcm[sampleOffset + i])
                                sampleOffset += count
                                encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                            }
                        }
                    }
                }

                val outIdx = encoder.dequeueOutputBuffer(info, 10_000)
                if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    progressed = true
                    trackIndex = muxer.addTrack(encoder.outputFormat)
                    muxer.start()
                    muxerStarted = true
                } else if (outIdx >= 0) {
                    progressed = true
                    val outBuf = encoder.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        muxer.writeSampleData(trackIndex, outBuf, info)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                }
                if (progressed) idleLoops = 0 else idleLoops++
            }
            if (muxerStarted) muxer.stop()
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { muxer.release() }
        }
    }

    private fun encodeAacToAdts(
        stereoPcm: ShortArray,
        sampleRate: Int,
        bitrateBps: Int,
        outFile: File
    ) {
        val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val freqIdx = adtsFreqIndex(sampleRate)
        FileOutputStream(outFile).use { fos ->
            try {
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()
                val info = MediaCodec.BufferInfo()
                var sampleOffset = 0
                var inputDone = false
                var outputDone = false
                var idleLoops = 0
                val totalShorts = stereoPcm.size

                while (!outputDone && idleLoops < 400) {
                    var progressed = false
                    if (!inputDone) {
                        val inIdx = encoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                progressed = true
                                inBuf.clear()
                                val maxShorts = (inBuf.remaining() / 2).and(1.inv())
                                val remaining = totalShorts - sampleOffset
                                if (remaining <= 0) {
                                    val ptsUs = (sampleOffset / 2L) * 1_000_000L / sampleRate
                                    encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val count = minOf(maxShorts, remaining)
                                    val ptsUs = (sampleOffset / 2L) * 1_000_000L / sampleRate
                                    val bb = inBuf.order(ByteOrder.LITTLE_ENDIAN)
                                    for (i in 0 until count) bb.putShort(stereoPcm[sampleOffset + i])
                                    sampleOffset += count
                                    encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                                }
                            }
                        }
                    }
                    val outIdx = encoder.dequeueOutputBuffer(info, 10_000)
                    if (outIdx >= 0) {
                        progressed = true
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                            val packet = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.get(packet)
                            fos.write(buildAdtsHeader(packet.size, freqIdx, 2))
                            fos.write(packet)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                    if (progressed) idleLoops = 0 else idleLoops++
                }
            } finally {
                runCatching { encoder.stop() }
                runCatching { encoder.release() }
            }
        }
    }

    private fun encodeRawCodecStream(
        stereoPcm: ShortArray,
        sampleRate: Int,
        mime: String,
        bitrateBps: Int,
        outFile: File
    ) {
        val format = MediaFormat.createAudioFormat(mime, sampleRate, 2).apply {
            if (bitrateBps > 0) setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16 * 1024)
        }
        val encoder = MediaCodec.createEncoderByType(mime)
        FileOutputStream(outFile).use { fos ->
            try {
                encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                encoder.start()
                val info = MediaCodec.BufferInfo()
                var sampleOffset = 0
                var inputDone = false
                var outputDone = false
                var idleLoops = 0
                val totalShorts = stereoPcm.size

                while (!outputDone && idleLoops < 400) {
                    var progressed = false
                    if (!inputDone) {
                        val inIdx = encoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                progressed = true
                                inBuf.clear()
                                val maxShorts = (inBuf.remaining() / 2).and(1.inv())
                                val remaining = totalShorts - sampleOffset
                                if (remaining <= 0) {
                                    val ptsUs = (sampleOffset / 2L) * 1_000_000L / sampleRate
                                    encoder.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    val count = minOf(maxShorts, remaining)
                                    val ptsUs = (sampleOffset / 2L) * 1_000_000L / sampleRate
                                    val bb = inBuf.order(ByteOrder.LITTLE_ENDIAN)
                                    for (i in 0 until count) bb.putShort(stereoPcm[sampleOffset + i])
                                    sampleOffset += count
                                    encoder.queueInputBuffer(inIdx, 0, count * 2, ptsUs, 0)
                                }
                            }
                        }
                    }
                    val outIdx = encoder.dequeueOutputBuffer(info, 10_000)
                    if (outIdx >= 0) {
                        progressed = true
                        val outBuf = encoder.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            val packet = ByteArray(info.size)
                            outBuf.position(info.offset)
                            outBuf.get(packet)
                            fos.write(packet)
                        }
                        encoder.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true
                    }
                    if (progressed) idleLoops = 0 else idleLoops++
                }
            } finally {
                runCatching { encoder.stop() }
                runCatching { encoder.release() }
            }
        }
    }

    private fun buildAdtsHeader(aacPacketLen: Int, freqIdx: Int, channelCfg: Int): ByteArray {
        val fullLen = aacPacketLen + 7
        val profile = 2 // AAC LC
        return byteArrayOf(
            0xFF.toByte(),
            0xF9.toByte(),
            (((profile - 1) shl 6) + (freqIdx shl 2) + (channelCfg shr 2)).toByte(),
            (((channelCfg and 3) shl 6) + (fullLen shr 11)).toByte(),
            ((fullLen and 0x7FF) shr 3).toByte(),
            (((fullLen and 7) shl 5) + 0x1F).toByte(),
            0xFC.toByte()
        )
    }

    private fun adtsFreqIndex(sr: Int): Int = when (sr) {
        96000 -> 0
        88200 -> 1
        64000 -> 2
        48000 -> 3
        44100 -> 4
        32000 -> 5
        24000 -> 6
        22050 -> 7
        16000 -> 8
        12000 -> 9
        11025 -> 10
        8000 -> 11
        else -> 4
    }

    private fun loadScaledJpegBytes(uri: Uri): ByteArray? {
        return runCatching {
            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } ?: return null
            val scale = 512f / maxOf(bmp.width, bmp.height).coerceAtLeast(1)
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(64), (bmp.height * scale).toInt().coerceAtLeast(64), true)
            } else bmp
            val bos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 88, bos)
            if (scaled != bmp) scaled.recycle()
            bmp.recycle()
            bos.toByteArray()
        }.getOrNull()
    }
}
