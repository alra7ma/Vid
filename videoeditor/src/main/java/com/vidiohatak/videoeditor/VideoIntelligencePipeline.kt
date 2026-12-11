package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.vidiohatak.audioeditor.AudioCapabilityInspector
import com.vidiohatak.audioeditor.AudioFormatExporter
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.DubbingProjectState
import com.vidiohatak.domain.DubbingSegment
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.SpeakerLectureReport
import com.vidiohatak.domain.SubtitleCue
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.TranscriptSegment
import com.vidiohatak.domain.VideoIntelligenceIndex
import com.vidiohatak.domain.VideoSearchMatch
import com.vidiohatak.domain.VideoSearchMatchSource
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ExtractedAudioChunk(
    val offsetMs: Long,
    val durationMs: Long,
    val mimeType: String,
    val bytes: ByteArray
)

data class SampledVideoFrame(
    val timestampMs: Long,
    val bitmap: Bitmap,
    val thumbnailPath: String
)

object VideoIntelligencePipeline {

    private const val CHUNK_WINDOW_MS = 360_000L // 6-minute slices stay well under 20 MB inline limit

    suspend fun extractCompactSpeechChunks(
        context: Context,
        sourceUri: Uri,
        storageManager: StorageWorkspaceManager,
        exporter: AudioFormatExporter,
        durationMsHint: Long = 0L,
        onProgress: (Float) -> Unit = {}
    ): AppResult<Pair<List<ExtractedAudioChunk>, Long>> = withContext(Dispatchers.IO) {
        try {
            val totalDurationMs = if (durationMsHint > 0L) durationMsHint else probeDurationMs(context, sourceUri)
            val effectiveDur = totalDurationMs.coerceAtLeast(1_000L)
            val windows = mutableListOf<Pair<Long, Long?>>()
            if (effectiveDur <= CHUNK_WINDOW_MS) {
                windows.add(0L to null)
            } else {
                var start = 0L
                while (start < effectiveDur) {
                    val end = min(start + CHUNK_WINDOW_MS, effectiveDur)
                    windows.add(start to end)
                    if (end >= effectiveDur) break
                    start = end
                }
            }

            val chunks = mutableListOf<ExtractedAudioChunk>()
            for ((idx, range) in windows.withIndex()) {
                currentCoroutineContext().ensureActive()
                onProgress(((idx.toFloat()) / windows.size.toFloat()).coerceIn(0.05f, 0.9f))
                val decoded = AudioCapabilityInspector.decodeToStereoPcm(
                    context = context,
                    sourceUri = sourceUri,
                    trimStartMs = range.first,
                    trimEndMs = range.second,
                    targetSampleRate = 16_000
                )
                if (decoded.samplesStereo.isEmpty()) continue
                val res = exporter.exportStereoPcm(
                    stereoPcm = decoded.samplesStereo,
                    sampleRate = decoded.sampleRate,
                    format = com.vidiohatak.domain.AudioOutputFormat.M4A,
                    bitrateKbps = 48,
                    outputPrefix = "intel_chunk_${idx}"
                )
                when (res) {
                    is AppResult.Success -> {
                        val file = res.data
                        val bytes = runCatching { file.readBytes() }.getOrNull()
                        runCatching { file.delete() }
                        if (bytes != null && bytes.isNotEmpty()) {
                            chunks.add(
                                ExtractedAudioChunk(
                                    offsetMs = range.first,
                                    durationMs = decoded.durationMs,
                                    mimeType = "audio/mp4",
                                    bytes = bytes
                                )
                            )
                        }
                    }
                    is AppResult.Error -> return@withContext AppResult.Error(res.message, res.cause)
                }
            }

            if (chunks.isEmpty()) {
                AppResult.Error("لم يتم العثور على مسار صوتي قابل للاستخراج في هذا الفيديو.")
            } else {
                onProgress(1f)
                AppResult.Success(chunks to effectiveDur)
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("تعذر استخراج الصوت من الفيديو: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    suspend fun sampleFramesForOcr(
        context: Context,
        sourceUri: Uri,
        storageManager: StorageWorkspaceManager,
        durationMsHint: Long = 0L,
        maxFrames: Int = 10,
        onProgress: (Float) -> Unit = {}
    ): AppResult<List<SampledVideoFrame>> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val sampled = mutableListOf<SampledVideoFrame>()
        try {
            retriever.setDataSource(context, sourceUri)
            val metaDur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val durMs = max(durationMsHint, metaDur).coerceAtLeast(1_500L)
            val count = maxFrames.coerceIn(2, 16)
            val thumbsDir = File(storageManager.exportsDir.parentFile ?: context.filesDir, "intelligence_thumbs").apply {
                mkdirs()
            }
            val uriHash = sourceUri.toString().hashCode().toUInt().toString(16)

            for (i in 0 until count) {
                currentCoroutineContext().ensureActive()
                onProgress(((i + 1).toFloat() / count.toFloat()).coerceIn(0.05f, 0.98f))
                val frac = if (count == 1) 0.5 else 0.04 + (0.92 * i.toDouble() / (count - 1).toDouble())
                val tsMs = (durMs * frac).toLong().coerceIn(0L, durMs)
                val rawBmp = runCatching {
                    retriever.getFrameAtTime(tsMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull() ?: continue

                val scaled = scaleBitmapForOcr(rawBmp, maxSidePx = 960)
                if (scaled !== rawBmp) rawBmp.recycle()

                val thumbFile = File(thumbsDir, "ocr_${uriHash}_${tsMs}.jpg")
                FileOutputStream(thumbFile).use { fos ->
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, fos)
                }
                sampled.add(
                    SampledVideoFrame(
                        timestampMs = tsMs,
                        bitmap = scaled,
                        thumbnailPath = thumbFile.absolutePath
                    )
                )
            }
            if (sampled.isEmpty()) {
                AppResult.Error("تعذر التقاط إطارات صالحة من الفيديو لفحص OCR.")
            } else {
                onProgress(1f)
                AppResult.Success(sampled)
            }
        } catch (ce: CancellationException) {
            sampled.forEach { runCatching { if (!it.bitmap.isRecycled) it.bitmap.recycle() } }
            throw ce
        } catch (t: Throwable) {
            sampled.forEach { runCatching { if (!it.bitmap.isRecycled) it.bitmap.recycle() } }
            AppResult.Error("فشل استخراج إطارات الفحص البصري: ${t.localizedMessage ?: "خطأ"}", t)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleBitmapForOcr(src: Bitmap, maxSidePx: Int): Bitmap {
        val maxDim = max(src.width, src.height)
        if (maxDim <= maxSidePx) return src
        val ratio = maxSidePx.toFloat() / maxDim.toFloat()
        val w = (src.width * ratio).roundToInt().coerceAtLeast(64)
        val h = (src.height * ratio).roundToInt().coerceAtLeast(64)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun probeDurationMs(context: Context, uri: Uri): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (_: Throwable) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun exportTranscriptTxtFile(
        storageManager: StorageWorkspaceManager,
        videoTitle: String,
        segments: List<TranscriptSegment>,
        useTranslation: Boolean = false
    ): AppResult<File> = withContext(Dispatchers.IO) {
        if (segments.isEmpty()) return@withContext AppResult.Error("لا يوجد نص مفرغ لحفظه.")
        runCatching {
            val file = storageManager.createExportFile("transcript", "txt")
            val content = buildString {
                appendLine("التفريغ النصي — $videoTitle")
                appendLine("=".repeat(32))
                segments.forEach { seg ->
                    val speakerPrefix = seg.speakerLabel?.let { "[$it] " } ?: ""
                    val body = if (useTranslation && seg.translatedText.isNotBlank()) seg.translatedText else seg.text
                    append('[')
                    append(Formatters.formatDurationMs(seg.startMs))
                    append(" -> ")
                    append(Formatters.formatDurationMs(seg.endMs))
                    append("] ")
                    append(speakerPrefix)
                    appendLine(body)
                }
            }
            file.writeText(content, Charsets.UTF_8)
            AppResult.Success(file)
        }.getOrElse { AppResult.Error("تعذر حفظ ملف TXT: ${it.localizedMessage}", it) }
    }

    suspend fun exportLectureNotesFile(
        storageManager: StorageWorkspaceManager,
        videoTitle: String,
        report: SpeakerLectureReport,
        segments: List<TranscriptSegment>,
        asMarkdown: Boolean = true
    ): AppResult<File> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = if (asMarkdown) "md" else "txt"
            val file = storageManager.createExportFile("lecture_notes", ext)
            file.writeText(formatLectureNotesContent(videoTitle, report, segments, asMarkdown), Charsets.UTF_8)
            AppResult.Success(file)
        }.getOrElse { AppResult.Error("تعذر تصدير ملاحظات المحاضرة: ${it.localizedMessage}", it) }
    }

    fun formatLectureNotesContent(
        videoTitle: String,
        report: SpeakerLectureReport,
        segments: List<TranscriptSegment>,
        asMarkdown: Boolean
    ): String = buildString {
        if (asMarkdown) appendLine("# ملاحظات المحاضرة: $videoTitle") else appendLine("ملاحظات المحاضرة: $videoTitle")
        appendLine()
        appendLine("> تنويه: ${report.speakerModeDisclosure}")
        appendLine()
        if (report.topics.isNotEmpty()) {
            appendLine(if (asMarkdown) "## النقاط والمحاور" else "النقاط والمحاور:")
            report.topics.forEach { appendLine("- $it") }
            appendLine()
        }
        if (report.qaItems.isNotEmpty()) {
            appendLine(if (asMarkdown) "## الأسئلة والأجوبة" else "الأسئلة والأجوبة:")
            report.qaItems.forEach { qa ->
                appendLine("- [${Formatters.formatDurationMs(qa.timestampMs)}] س: ${qa.question}")
                appendLine("  ج: ${qa.answer}")
            }
            appendLine()
        }
        if (report.actionItems.isNotEmpty()) {
            appendLine(if (asMarkdown) "## المهام والتوصيات" else "المهام والتوصيات:")
            report.actionItems.forEach { appendLine("- [ ] $it") }
            appendLine()
        }
        if (report.timelineIndex.isNotEmpty()) {
            appendLine(if (asMarkdown) "## فهرس المحاضرة الزمني" else "فهرس المحاضرة الزمني:")
            report.timelineIndex.forEach { ch ->
                appendLine("- [${Formatters.formatDurationMs(ch.timestampMs)}] ${ch.title} ${if (ch.summary.isNotBlank()) "— ${ch.summary}" else ""}")
            }
            appendLine()
        }
        if (segments.isNotEmpty()) {
            appendLine(if (asMarkdown) "## التفريغ الزمني" else "التفريغ الزمني:")
            segments.forEach { seg ->
                val spk = seg.speakerLabel?.let { "($it) " } ?: ""
                appendLine("- [${Formatters.formatDurationMs(seg.startMs)}] $spk${seg.text}")
            }
        }
    }
}

object VideoContentSearchEngine {

    private val arabicDiacriticsRegex = Regex("[\u064B-\u065F\u0670\u0640]")

    fun normalizeText(raw: String): String {
        if (raw.isBlank()) return ""
        val noDiacritics = raw.replace(arabicDiacriticsRegex, "")
        val normalizedChars = buildString(noDiacritics.length) {
            for (ch in noDiacritics) {
                when (ch) {
                    'أ', 'إ', 'آ', 'ٱ' -> append('ا')
                    'ى' -> append('ي')
                    'ة' -> append('ه')
                    'ؤ' -> append('و')
                    'ئ' -> append('ي')
                    else -> append(ch.lowercaseChar())
                }
            }
        }
        return normalizedChars.trim().replace(Regex("\\s+"), " ")
    }

    fun search(
        query: String,
        indexes: List<VideoIntelligenceIndex>
    ): List<VideoSearchMatch> {
        val normQuery = normalizeText(query)
        if (normQuery.isBlank()) return emptyList()
        val queryTokens = normQuery.split(' ').filter { it.isNotBlank() }
        if (queryTokens.isEmpty()) return emptyList()

        val matches = mutableListOf<VideoSearchMatch>()
        for (index in indexes) {
            val ocrThumbs = index.ocrHits.mapNotNull { hit -> hit.thumbnailPath?.let { hit.timestampMs to it } }

            for (seg in index.transcriptSegments) {
                val haystack = normalizeText("${seg.text} ${seg.translatedText}")
                if (matchesQuery(haystack, normQuery, queryTokens)) {
                    val nearestThumb = ocrThumbs.minByOrNull { kotlin.math.abs(it.first - seg.startMs) }?.second
                    matches.add(
                        VideoSearchMatch(
                            id = UUID.randomUUID().toString(),
                            videoUri = index.videoUri,
                            videoTitle = index.videoTitle,
                            source = VideoSearchMatchSource.SPEECH,
                            timestampMs = seg.startMs,
                            snippet = seg.text,
                            matchedQuery = query,
                            thumbnailPath = nearestThumb
                        )
                    )
                }
            }

            for (hit in index.ocrHits) {
                val haystack = normalizeText(hit.detectedText)
                if (matchesQuery(haystack, normQuery, queryTokens)) {
                    matches.add(
                        VideoSearchMatch(
                            id = UUID.randomUUID().toString(),
                            videoUri = index.videoUri,
                            videoTitle = index.videoTitle,
                            source = VideoSearchMatchSource.OCR,
                            timestampMs = hit.timestampMs,
                            snippet = hit.detectedText,
                            matchedQuery = query,
                            thumbnailPath = hit.thumbnailPath
                        )
                    )
                }
            }
        }

        return matches.sortedWith(compareBy<VideoSearchMatch> { it.videoTitle }.thenBy { it.timestampMs })
    }

    private fun matchesQuery(haystack: String, phrase: String, tokens: List<String>): Boolean {
        if (haystack.isBlank()) return false
        if (haystack.contains(phrase)) return true
        return tokens.all { token -> haystack.contains(token) }
    }
}

object DubbingAudioSyncEngine {

    /**
     * Pure helper placing segment PCM samples onto an aligned stereo PCM timeline at segment startMs.
     * Slightly compresses segment speed (up to 1.5x) if TTS speech exceeds available window before next line.
     */
    fun alignSegmentsToTimelinePcm(
        sampleRate: Int,
        totalDurationMs: Long,
        segmentSamples: List<Pair<DubbingSegment, ShortArray>>
    ): ShortArray {
        val sorted = segmentSamples.sortedBy { it.first.startMs }
        val maxSegmentEndMs = sorted.maxOfOrNull { (seg, pcm) ->
            val clipDurMs = ((pcm.size / 2L) * 1000L) / sampleRate.toLong()
            seg.startMs + min(clipDurMs, (seg.endMs - seg.startMs).coerceAtLeast(1500L))
        } ?: 0L
        val effectiveDurMs = max(totalDurationMs, maxSegmentEndMs).coerceIn(1_000L, 1_800_000L)
        val totalFrames = ((effectiveDurMs * sampleRate.toLong()) / 1000L).toInt().coerceAtLeast(sampleRate)
        val out = ShortArray(totalFrames * 2)

        for (i in sorted.indices) {
            val (seg, rawPcm) = sorted[i]
            if (rawPcm.size < 2) continue
            val nextStartMs = sorted.getOrNull(i + 1)?.first?.startMs
            val windowMs = when {
                nextStartMs != null && nextStartMs > seg.startMs + 250L -> nextStartMs - seg.startMs
                else -> (seg.endMs - seg.startMs).coerceAtLeast(1200L)
            }
            val rawFrames = rawPcm.size / 2
            val maxWindowFrames = ((windowMs * sampleRate.toLong()) / 1000L).toInt().coerceAtLeast(1)

            val fitted = if (rawFrames > maxWindowFrames && rawFrames <= (maxWindowFrames * 1.55f).roundToInt()) {
                resampleToFrameCount(rawPcm, maxWindowFrames)
            } else {
                rawPcm
            }

            val startFrame = ((seg.startMs.coerceAtLeast(0L) * sampleRate.toLong()) / 1000L).toInt()
            val fittedFrames = fitted.size / 2
            val writableFrames = minOf(fittedFrames, maxWindowFrames, totalFrames - startFrame).coerceAtLeast(0)
            for (f in 0 until writableFrames) {
                val dstIdx = (startFrame + f) * 2
                val srcIdx = f * 2
                val l = (out[dstIdx].toInt() + fitted[srcIdx].toInt()).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                val r = (out[dstIdx + 1].toInt() + fitted[srcIdx + 1].toInt()).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                out[dstIdx] = l.toShort()
                out[dstIdx + 1] = r.toShort()
            }
        }
        return out
    }

    private fun resampleToFrameCount(stereoPcm: ShortArray, dstFrames: Int): ShortArray {
        val srcFrames = stereoPcm.size / 2
        if (srcFrames <= 1 || dstFrames <= 1) return stereoPcm
        val out = ShortArray(dstFrames * 2)
        val ratio = (srcFrames - 1).toDouble() / (dstFrames - 1).toDouble()
        for (i in 0 until dstFrames) {
            val pos = i * ratio
            val i0 = pos.toInt().coerceIn(0, srcFrames - 1)
            val i1 = (i0 + 1).coerceAtMost(srcFrames - 1)
            val frac = (pos - i0).toFloat()
            val l = stereoPcm[i0 * 2] + (stereoPcm[i1 * 2] - stereoPcm[i0 * 2]) * frac
            val r = stereoPcm[i0 * 2 + 1] + (stereoPcm[i1 * 2 + 1] - stereoPcm[i0 * 2 + 1]) * frac
            out[i * 2] = l.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            out[i * 2 + 1] = r.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    suspend fun buildSyncedDubTrack(
        context: Context,
        storageManager: StorageWorkspaceManager,
        exporter: AudioFormatExporter,
        segments: List<DubbingSegment>,
        totalDurationMs: Long
    ): AppResult<File> = withContext(Dispatchers.IO) {
        val ready = segments.filter { !it.ttsAudioPath.isNullOrBlank() && File(it.ttsAudioPath).exists() }
        if (ready.isEmpty()) {
            return@withContext AppResult.Error("قم بتوليد الصوت المدبلج للجمل أولاً قبل المزامنة.")
        }
        try {
            val sampleRate = 44_100
            val pairs = mutableListOf<Pair<DubbingSegment, ShortArray>>()
            for (seg in ready) {
                currentCoroutineContext().ensureActive()
                val decoded = AudioCapabilityInspector.decodeToStereoPcm(
                    context = context,
                    sourceUri = Uri.fromFile(File(seg.ttsAudioPath!!)),
                    targetSampleRate = sampleRate
                )
                pairs.add(seg to decoded.samplesStereo)
            }
            val timelinePcm = alignSegmentsToTimelinePcm(sampleRate, totalDurationMs, pairs)
            exporter.exportStereoPcm(
                stereoPcm = timelinePcm,
                sampleRate = sampleRate,
                format = com.vidiohatak.domain.AudioOutputFormat.M4A,
                bitrateKbps = 160,
                outputPrefix = "dubbed_synced_track"
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("تعذر مزامنة المسار المدبلج: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    /**
     * Builds a non-destructive MultiTrack project preserving Original Audio on its own independent track
     * alongside the synced Dubbed Voiceover track.
     */
    fun buildDubbedVideoProject(
        videoUri: String,
        videoTitle: String,
        durationMs: Long,
        syncedDubAudioUri: String,
        state: DubbingProjectState
    ): MultiTrackProjectState {
        val safeDur = durationMs.coerceAtLeast(2_000L)
        var project = MultiTrackTimelinePlanner.createDefaultProject("دبلجة: $videoTitle")
        val mainClip = MultiTrackClip(
            id = UUID.randomUUID().toString(),
            trackId = "track_main_video",
            title = videoTitle,
            mediaUri = videoUri,
            isImage = false,
            startTimeMs = 0L,
            durationMs = safeDur,
            sourceDurationMs = safeDur,
            trimStartMs = 0L,
            trimEndMs = safeDur,
            hasAudio = false // Original audio lives on independent ORIGINAL_AUDIO track
        )
        val origAudioClip = MultiTrackClip(
            id = UUID.randomUUID().toString(),
            trackId = "track_original_audio",
            title = "المسار الأصلي",
            mediaUri = videoUri,
            isImage = false,
            startTimeMs = 0L,
            durationMs = safeDur,
            sourceDurationMs = safeDur,
            trimStartMs = 0L,
            trimEndMs = safeDur,
            volume = state.originalAudioVolume.coerceIn(0f, 1.5f),
            hasAudio = true
        )
        val dubClip = MultiTrackClip(
            id = UUID.randomUUID().toString(),
            trackId = "track_voiceover",
            title = "الدبلجة المزامنة (${state.targetLanguage.labelAr})",
            mediaUri = syncedDubAudioUri,
            isImage = false,
            startTimeMs = 0L,
            durationMs = safeDur,
            sourceDurationMs = safeDur,
            trimStartMs = 0L,
            trimEndMs = safeDur,
            volume = state.dubbedAudioVolume.coerceIn(0f, 1.5f),
            hasAudio = true
        )

        project = project.copy(
            tracks = project.tracks.map { track ->
                when (track.kind) {
                    TimelineTrackKind.MAIN_VIDEO -> track.copy(clips = listOf(mainClip))
                    TimelineTrackKind.ORIGINAL_AUDIO -> track.copy(
                        isMuted = state.muteOriginalAudio,
                        volume = state.originalAudioVolume.coerceIn(0f, 1.5f),
                        clips = listOf(origAudioClip)
                    )
                    TimelineTrackKind.VOICEOVER -> track.copy(
                        isMuted = false,
                        volume = state.dubbedAudioVolume.coerceIn(0f, 1.5f),
                        clips = listOf(dubClip)
                    )
                    else -> track
                }
            }
        )
        return project
    }
}

object SubtitleBurnInProjectBuilder {

    fun toSubtitleCues(
        segments: List<TranscriptSegment>,
        preferTranslation: Boolean = false
    ): List<SubtitleCue> {
        return segments.mapIndexedNotNull { idx, seg ->
            val txt = if (preferTranslation && seg.translatedText.isNotBlank()) seg.translatedText else seg.text
            if (txt.isBlank()) null else SubtitleCue(
                index = idx + 1,
                startMs = seg.startMs,
                endMs = seg.endMs.coerceAtLeast(seg.startMs + 300L),
                text = txt
            )
        }
    }

    fun buildBurnInProject(
        videoUri: String,
        videoTitle: String,
        durationMs: Long,
        segments: List<TranscriptSegment>,
        preferTranslation: Boolean
    ): MultiTrackProjectState {
        val cues = toSubtitleCues(segments, preferTranslation)
        val maxEnd = max(durationMs, cues.maxOfOrNull { it.endMs } ?: 0L).coerceAtLeast(2_000L)
        var project = MultiTrackTimelinePlanner.createDefaultProject("دمج ترجمة: $videoTitle")
        val mainClip = MultiTrackClip(
            id = UUID.randomUUID().toString(),
            trackId = "track_main_video",
            title = videoTitle,
            mediaUri = videoUri,
            isImage = false,
            startTimeMs = 0L,
            durationMs = maxEnd,
            sourceDurationMs = maxEnd,
            trimStartMs = 0L,
            trimEndMs = maxEnd,
            hasAudio = true
        )
        val subtitleClips = cues.map { cue ->
            MultiTrackClip(
                id = UUID.randomUUID().toString(),
                trackId = "track_subtitles",
                title = "ترجمة ${cue.index}",
                textContent = cue.text,
                startTimeMs = cue.startMs,
                durationMs = (cue.endMs - cue.startMs).coerceAtLeast(400L),
                sourceDurationMs = (cue.endMs - cue.startMs).coerceAtLeast(400L),
                trimStartMs = 0L,
                trimEndMs = (cue.endMs - cue.startMs).coerceAtLeast(400L),
                compositing = ClipCompositingConfig(
                    posX = 0.5f,
                    posY = 0.86f,
                    fontSizeSp = 28f,
                    textColorArgb = 0xFFFFFFFFL,
                    backgroundColorArgb = 0xCC0B1120L
                )
            )
        }
        project = project.copy(
            tracks = project.tracks.map { track ->
                when (track.kind) {
                    TimelineTrackKind.MAIN_VIDEO -> track.copy(clips = listOf(mainClip))
                    TimelineTrackKind.SUBTITLES -> track.copy(clips = subtitleClips)
                    else -> track
                }
            }
        )
        return project
    }
}
