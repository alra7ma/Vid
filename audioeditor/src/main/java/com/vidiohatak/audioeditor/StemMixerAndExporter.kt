package com.vidiohatak.audioeditor

import android.content.Context
import android.net.Uri
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AudioMetadataConfig
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.SeparatedStemTrack
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.tanh

class StemMixerAndExporter(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager,
    private val formatExporter: AudioFormatExporter
) {
    /**
     * Pure PCM mixing math factoring mute, solo, and per-track gain with soft peak protection.
     */
    fun mixStemBuffers(
        tracks: List<SeparatedStemTrack>,
        pcmByFilePath: Map<String, ShortArray>
    ): ShortArray {
        val anySolo = tracks.any { it.solo }
        val activeTracks = tracks.filter { track ->
            if (anySolo) track.solo && !track.muted else !track.muted
        }
        if (activeTracks.isEmpty()) return ShortArray(0)

        var maxSamples = 0
        for (t in activeTracks) {
            val len = pcmByFilePath[t.filePath]?.size ?: 0
            if (len > maxSamples) maxSamples = len
        }
        if (maxSamples == 0) return ShortArray(0)

        val floatMix = FloatArray(maxSamples)
        var peakAbs = 0f
        for (track in activeTracks) {
            val pcm = pcmByFilePath[track.filePath] ?: continue
            val g = track.gain.coerceIn(0f, 2f)
            if (g <= 0.001f) continue
            for (i in pcm.indices) {
                val v = floatMix[i] + (pcm[i] / 32768f) * g
                floatMix[i] = v
                val av = abs(v)
                if (av > peakAbs) peakAbs = av
            }
        }

        val scale = if (peakAbs > 0.99f) 0.98f / peakAbs else 1f
        return ShortArray(maxSamples) { idx ->
            val v = if (scale < 1f) floatMix[idx] * scale else floatMix[idx]
            val soft = if (abs(v) > 0.96f) tanh(v.toDouble()).toFloat() else v
            (soft * 32767f).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }

    suspend fun loadTrackPcmMap(tracks: List<SeparatedStemTrack>): Pair<Int, Map<String, ShortArray>> =
        withContext(Dispatchers.IO) {
            var sampleRate = 44_100
            val map = LinkedHashMap<String, ShortArray>(tracks.size)
            for (t in tracks) {
                val f = File(t.filePath)
                if (!f.exists()) continue
                val wav = readWavPcmIfValid(f)
                if (wav != null) {
                    sampleRate = wav.first
                    map[t.filePath] = wav.second
                } else {
                    val dec = runCatching {
                        AudioCapabilityInspector.decodeToStereoPcm(context, Uri.fromFile(f), targetSampleRate = 44_100)
                    }.getOrNull()
                    if (dec != null) {
                        sampleRate = dec.sampleRate
                        map[t.filePath] = dec.samplesStereo
                    }
                }
            }
            sampleRate to map
        }

    suspend fun exportMergedMix(
        tracks: List<SeparatedStemTrack>,
        format: AudioOutputFormat,
        bitrateKbps: Int = 192,
        title: String = "مزيج المسارات"
    ): AppResult<File> = withContext(Dispatchers.IO) {
        val (sr, pcmMap) = loadTrackPcmMap(tracks)
        val mixed = mixStemBuffers(tracks, pcmMap)
        if (mixed.isEmpty()) {
            return@withContext AppResult.Error("لا توجد مسارات نشطة للدمج (تحقق من عدم كتم جميع المسارات).")
        }
        formatExporter.exportStereoPcm(
            stereoPcm = mixed,
            sampleRate = sr,
            format = format,
            bitrateKbps = bitrateKbps,
            outputPrefix = "stem_mix",
            metadata = AudioMetadataConfig(title = title)
        )
    }

    suspend fun saveSingleStem(
        track: SeparatedStemTrack,
        format: AudioOutputFormat,
        bitrateKbps: Int = 192
    ): AppResult<File> = withContext(Dispatchers.IO) {
        val src = File(track.filePath)
        if (!src.exists()) return@withContext AppResult.Error("ملف المسار المؤقت غير موجود.")
        if (format == AudioOutputFormat.WAV) {
            val out = storageManager.createExportFile("stem_${track.stemType.key}", "wav")
            src.copyTo(out, overwrite = true)
            return@withContext AppResult.Success(out)
        }
        val wav = readWavPcmIfValid(src)
        val pcm = wav?.second ?: run {
            AudioCapabilityInspector.decodeToStereoPcm(context, Uri.fromFile(src)).samplesStereo
        }
        val sr = wav?.first ?: track.sampleRate
        formatExporter.exportStereoPcm(
            stereoPcm = pcm,
            sampleRate = sr,
            format = format,
            bitrateKbps = bitrateKbps,
            outputPrefix = "stem_${track.stemType.key}",
            metadata = AudioMetadataConfig(title = track.stemType.labelAr)
        )
    }

    suspend fun exportAllStemsBatch(
        tracks: List<SeparatedStemTrack>,
        format: AudioOutputFormat,
        bitrateKbps: Int = 192
    ): AppResult<List<File>> = withContext(Dispatchers.IO) {
        val exported = ArrayList<File>(tracks.size)
        for (track in tracks) {
            when (val res = saveSingleStem(track, format, bitrateKbps)) {
                is AppResult.Success -> exported.add(res.data)
                is AppResult.Error -> return@withContext AppResult.Error(res.message)
            }
        }
        if (exported.isEmpty()) AppResult.Error("لا توجد مسارات متاحة للتصدير.")
        else AppResult.Success(exported)
    }

    companion object {
        fun readWavPcmIfValid(file: File): Pair<Int, ShortArray>? {
            val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
            if (bytes.size < 44) return null
            if (String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
            if (String(bytes, 8, 4, Charsets.US_ASCII) != "WAVE") return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val channels = bb.getShort(22).toInt()
            val sampleRate = bb.getInt(24)
            var offset = 12
            while (offset + 8 <= bytes.size) {
                val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
                val chunkSize = bb.getInt(offset + 4).coerceAtLeast(0)
                val payloadStart = offset + 8
                if (chunkId == "data" && payloadStart + chunkSize <= bytes.size) {
                    val shortCount = chunkSize / 2
                    val raw = ShortArray(shortCount)
                    val dataBuf = ByteBuffer.wrap(bytes, payloadStart, chunkSize).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until shortCount) raw[i] = dataBuf.getShort()
                    val stereo = if (channels == 1) {
                        ShortArray(raw.size * 2).also { s ->
                            for (i in raw.indices) {
                                s[i * 2] = raw[i]
                                s[i * 2 + 1] = raw[i]
                            }
                        }
                    } else raw
                    return sampleRate to stereo
                }
                offset = payloadStart + chunkSize + (chunkSize % 2)
            }
            return null
        }
    }
}
