package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.FaceDetector
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.vidiohatak.audioeditor.AudioCapabilityInspector
import com.vidiohatak.audioeditor.AudioIntelligenceAnalyzer
import com.vidiohatak.audioeditor.AudioWaveformAndMetrics
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AnalyzedMontageSegment
import com.vidiohatak.domain.AutoMontageReport
import com.vidiohatak.domain.AutoMontageStyle
import com.vidiohatak.domain.BeatSyncAnalysis
import com.vidiohatak.domain.BeatSyncMode
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.CompositingShapeKind
import com.vidiohatak.domain.CreatorAudioAsset
import com.vidiohatak.domain.CreatorMediaAsset
import com.vidiohatak.domain.MontageSegmentTag
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.ShortClipCandidate
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.VideoTransitionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object AutoMontageMath {

    fun computeSharpnessScore(luma: FloatArray, width: Int, height: Int): Float {
        if (width < 4 || height < 4 || luma.size != width * height) return 0f
        var sumEnergy = 0f
        var count = 0
        for (y in 1 until (height - 1) step 2) {
            val row = y * width
            for (x in 1 until (width - 1) step 2) {
                val center = luma[row + x]
                val gx = abs(luma[row + x + 1] - center)
                val gy = abs(luma[(y + 1) * width + x] - center)
                sumEnergy += gx + gy
                count++
            }
        }
        val avg = sumEnergy / count.coerceAtLeast(1)
        return (avg * 4.5f).coerceIn(0f, 1f)
    }

    fun computeBrightnessScore(luma: FloatArray): Float {
        if (luma.isEmpty()) return 0f
        var sum = 0f
        for (v in luma) sum += v
        val mean = sum / luma.size
        // Peak at balanced mid-bright exposure (~0.48), penalize crushed blacks or blown whites
        val dist = abs(mean - 0.48f)
        return (1f - dist * 1.9f).coerceIn(0f, 1f)
    }

    fun computeColorHistogram24(bitmap: Bitmap): FloatArray {
        val w = bitmap.width.coerceAtLeast(1)
        val h = bitmap.height.coerceAtLeast(1)
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val hist = FloatArray(24) // 8 bins R, 8 bins G, 8 bins B
        var count = 0
        val step = max(1, px.size / 1500)
        var i = 0
        while (i < px.size) {
            val c = px[i]
            hist[((Color.red(c) * 8) / 256).coerceIn(0, 7)]++
            hist[8 + ((Color.green(c) * 8) / 256).coerceIn(0, 7)]++
            hist[16 + ((Color.blue(c) * 8) / 256).coerceIn(0, 7)]++
            count++
            i += step
        }
        val denom = (count * 3).coerceAtLeast(1).toFloat()
        for (k in hist.indices) hist[k] /= denom
        return hist
    }

    fun histogramSimilarity(a: FloatArray, b: FloatArray): Float {
        if (a.size != b.size || a.isEmpty()) return 0f
        var intersection = 0f
        for (i in a.indices) {
            intersection += min(a[i], b[i])
        }
        return intersection.coerceIn(0f, 1f)
    }

    /**
     * Estimates visual saliency centroid (focusX, focusY in 0..1) using local gradient energy
     * combined with natural skin-hue bias so 9:16 Auto Reframe keeps active subjects centered.
     */
    fun computeSaliencyCenter(bitmap: Bitmap): Pair<Float, Float> {
        val w = bitmap.width.coerceAtLeast(4)
        val h = bitmap.height.coerceAtLeast(4)
        val px = IntArray(w * h)
        bitmap.getPixels(px, 0, w, 0, 0, w, h)
        val luma = FloatArray(w * h) { idx ->
            val c = px[idx]
            (Color.red(c) * 0.299f + Color.green(c) * 0.587f + Color.blue(c) * 0.114f) / 255f
        }

        var weightSum = 0.0
        var sumX = 0.0
        var sumY = 0.0
        for (y in 1 until (h - 1) step 2) {
            val row = y * w
            for (x in 1 until (w - 1) step 2) {
                val center = luma[row + x]
                val gx = abs(luma[row + x + 1] - center)
                val gy = abs(luma[(y + 1) * w + x] - center)
                val c = px[row + x]
                val r = Color.red(c)
                val g = Color.green(c)
                val b = Color.blue(c)
                val skinBoost = if (r > 95 && g > 40 && b > 20 && r > g && r > b && abs(r - g) > 15) 0.35f else 0f
                val wxy = (gx + gy + skinBoost).toDouble()
                if (wxy > 0.08) {
                    weightSum += wxy
                    sumX += (x.toDouble() / w) * wxy
                    sumY += (y.toDouble() / h) * wxy
                }
            }
        }
        if (weightSum < 1e-4) return 0.5f to 0.45f
        val fx = (sumX / weightSum).toFloat().coerceIn(0.15f, 0.85f)
        val fy = (sumY / weightSum).toFloat().coerceIn(0.15f, 0.85f)
        return fx to fy
    }

    fun classifyWindow(
        style: AutoMontageStyle,
        sharpness: Float,
        shakeScore: Float,
        audioEnergy: Float,
        sceneChangeDelta: Float,
        duplicateSimilarity: Float,
        hasSilenceOverlap: Boolean
    ): Pair<MontageSegmentTag, Boolean> {
        return when {
            shakeScore > style.maxShakeScore -> MontageSegmentTag.SHAKY_SHOT to false
            duplicateSimilarity > 0.91f && sceneChangeDelta < 0.12f -> MontageSegmentTag.DUPLICATE_SCENE to false
            hasSilenceOverlap && audioEnergy < 0.09f && sharpness < style.minSharpness + 0.12f ->
                MontageSegmentTag.SILENCE to false
            audioEnergy >= 0.55f && sharpness >= style.minSharpness -> MontageSegmentTag.HIGHLIGHT to true
            sceneChangeDelta >= 0.30f && sharpness >= style.minSharpness -> MontageSegmentTag.SCENE_CHANGE to true
            sharpness >= style.minSharpness -> MontageSegmentTag.GOOD_SHOT to true
            else -> MontageSegmentTag.SHAKY_SHOT to false
        }
    }
}

object AutoMontageAnalyzer {

    suspend fun analyzeVideos(
        context: Context,
        assets: List<CreatorMediaAsset>,
        style: AutoMontageStyle,
        onProgress: (Float) -> Unit = {}
    ): AppResult<AutoMontageReport> = withContext(Dispatchers.IO) {
        if (assets.isEmpty()) {
            return@withContext AppResult.Error("أضف فيديو أو صورة واحدة على الأقل للتحليل.")
        }
        val allSegments = mutableListOf<AnalyzedMontageSegment>()
        val total = assets.size.coerceAtLeast(1)

        assets.forEachIndexed { idx, asset ->
            coroutineContext.ensureActive()
            onProgress(idx / total.toFloat())
            if (asset.isImage) {
                allSegments.add(
                    AnalyzedMontageSegment(
                        id = UUID.randomUUID().toString(),
                        sourceUri = asset.uri,
                        sourceTitle = asset.title,
                        startMs = 0L,
                        endMs = style.preferredClipMs,
                        sharpnessScore = 0.85f,
                        shakeScore = 0.0f,
                        audioEnergyScore = 0.25f,
                        sceneChangeDelta = 0.5f,
                        duplicateSimilarity = 0.0f,
                        tag = MontageSegmentTag.GOOD_SHOT,
                        isIncluded = true
                    )
                )
            } else {
                val analyzed = analyzeSingleVideo(context, asset, style)
                allSegments.addAll(analyzed)
            }
        }
        onProgress(1f)

        val transition = when (style) {
            AutoMontageStyle.AUTO_SHORT_VIDEO, AutoMontageStyle.AUTO_PRODUCT_AD -> VideoTransitionType.PUSH
            AutoMontageStyle.AUTO_FAMILY_MOVIE, AutoMontageStyle.AUTO_TRAVEL_MOVIE -> VideoTransitionType.CROSSFADE
            AutoMontageStyle.AUTO_EDUCATIONAL -> VideoTransitionType.SLIDE
            AutoMontageStyle.AUTO_HIGHLIGHT_REEL -> VideoTransitionType.ZOOM
        }

        val incCount = allSegments.count { it.isIncluded }
        val excCount = allSegments.size - incCount
        val summary = "تم تحليل ${allSegments.size} مقطعاً: مقبول ($incCount) • مستبعد ($excCount: اهتزاز/صمت/تكرار). يمكنك استعادة أي مقطع مستبعد."
        AppResult.Success(
            AutoMontageReport(
                style = style,
                segments = allSegments,
                suggestedTransition = transition,
                summaryAr = summary
            )
        )
    }

    private suspend fun analyzeSingleVideo(
        context: Context,
        asset: CreatorMediaAsset,
        style: AutoMontageStyle
    ): List<AnalyzedMontageSegment> {
        val uri = Uri.parse(asset.uri)
        val retriever = MediaMetadataRetriever()
        val segments = mutableListOf<AnalyzedMontageSegment>()
        try {
            retriever.setDataSource(context, uri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(1000L) ?: asset.sourceDurationMs.coerceAtLeast(2000L)

            // Audio silence & energy analysis (optional if video has no audio track)
            val audioReportAndPeaks = runCatching {
                val pcm = AudioCapabilityInspector.decodeToStereoPcm(
                    context = context,
                    sourceUri = uri,
                    trimStartMs = 0L,
                    trimEndMs = min(durationMs, 90_000L),
                    targetSampleRate = 22_050
                )
                val report = AudioIntelligenceAnalyzer.analyze(pcm.samplesStereo, pcm.sampleRate, asset.title)
                val peaks = AudioWaveformAndMetrics.extractWaveformPeaks(pcm.samplesStereo, 32)
                report to peaks
            }.getOrNull()

            val windowMs = style.preferredClipMs.coerceIn(1600L, 6000L)
            val maxWindows = min(14, (durationMs / windowMs).toInt().coerceAtLeast(1))
            val stepMs = durationMs / maxWindows.coerceAtLeast(1)

            var prevLuma: FloatArray? = null
            var prevHist: FloatArray? = null
            var prevW = 0
            var prevH = 0

            for (wIdx in 0 until maxWindows) {
                coroutineContext.ensureActive()
                val startMs = wIdx * stepMs
                val endMs = min(durationMs, startMs + stepMs)
                val midMs = (startMs + endMs) / 2L
                val rawBmp = retriever.getFrameAtTime(midMs * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: continue
                val small = Bitmap.createScaledBitmap(rawBmp, 128, 72, true)
                if (small !== rawBmp) rawBmp.recycle()

                val luma = MotionAndStabilizationMath.extractLumaArray(small)
                val sharpness = AutoMontageMath.computeSharpnessScore(luma, small.width, small.height)
                val hist = AutoMontageMath.computeColorHistogram24(small)

                var shakeScore = 0.08f
                var sceneDelta = 0.35f
                var dupSim = 0.0f
                if (prevLuma != null && prevHist != null && prevW == small.width && prevH == small.height) {
                    val (dx, dy) = MotionAndStabilizationMath.estimateTranslationLuma(prevLuma, luma, small.width, small.height, maxSearchPx = 10)
                    shakeScore = (sqrt(dx * dx + dy * dy) / 11f).coerceIn(0f, 1f)
                    val sim = AutoMontageMath.histogramSimilarity(prevHist, hist)
                    dupSim = sim
                    sceneDelta = (1f - sim).coerceIn(0f, 1f)
                }

                val peaks = audioReportAndPeaks?.second.orEmpty()
                val audioEnergy = if (peaks.isNotEmpty()) {
                    val pIdx = ((midMs.toFloat() / durationMs.toFloat()) * peaks.lastIndex).roundToInt().coerceIn(0, peaks.lastIndex)
                    peaks[pIdx]
                } else 0.30f

                val hasSilence = audioReportAndPeaks?.first?.silenceRegions?.any { sr ->
                    sr.startMs <= midMs && sr.endMs >= midMs
                } == true

                val (tag, included) = AutoMontageMath.classifyWindow(
                    style = style,
                    sharpness = sharpness,
                    shakeScore = shakeScore,
                    audioEnergy = audioEnergy,
                    sceneChangeDelta = sceneDelta,
                    duplicateSimilarity = dupSim,
                    hasSilenceOverlap = hasSilence
                )

                val reason = when (tag) {
                    MontageSegmentTag.SHAKY_SHOT -> "اهتزاز مرتفع (${(shakeScore * 100).roundToInt()}٪) أو حدة منخفضة"
                    MontageSegmentTag.DUPLICATE_SCENE -> "تشابه بصري عالٍ مع المشهد السابق (${(dupSim * 100).roundToInt()}٪)"
                    MontageSegmentTag.SILENCE -> "فترة صمت مع نشاط بصري منخفض"
                    else -> ""
                }

                segments.add(
                    AnalyzedMontageSegment(
                        id = UUID.randomUUID().toString(),
                        sourceUri = asset.uri,
                        sourceTitle = asset.title,
                        startMs = startMs,
                        endMs = endMs,
                        sharpnessScore = sharpness,
                        shakeScore = shakeScore,
                        audioEnergyScore = audioEnergy,
                        sceneChangeDelta = sceneDelta,
                        duplicateSimilarity = dupSim,
                        tag = tag,
                        isIncluded = included,
                        exclusionReasonAr = reason
                    )
                )
                prevLuma = luma
                prevHist = hist
                prevW = small.width
                prevH = small.height
                small.recycle()
            }
        } catch (_: Throwable) {
            if (segments.isEmpty()) {
                segments.add(
                    AnalyzedMontageSegment(
                        id = UUID.randomUUID().toString(),
                        sourceUri = asset.uri,
                        sourceTitle = asset.title,
                        startMs = 0L,
                        endMs = asset.sourceDurationMs.coerceIn(1500L, 6000L),
                        sharpnessScore = 0.7f,
                        shakeScore = 0.1f,
                        audioEnergyScore = 0.4f,
                        sceneChangeDelta = 0.4f,
                        duplicateSimilarity = 0.0f,
                        tag = MontageSegmentTag.GOOD_SHOT,
                        isIncluded = true
                    )
                )
            }
        } finally {
            runCatching { retriever.release() }
        }
        return segments
    }
}

object BeatSyncPlanner {

    suspend fun analyzeAudio(
        context: Context,
        audioUri: Uri,
        title: String
    ): AppResult<BeatSyncAnalysis> = withContext(Dispatchers.IO) {
        try {
            val pcm = AudioCapabilityInspector.decodeToStereoPcm(
                context = context,
                sourceUri = audioUri,
                trimStartMs = 0L,
                trimEndMs = 120_000L,
                targetSampleRate = 22_050
            )
            val report = AudioIntelligenceAnalyzer.analyze(pcm.samplesStereo, pcm.sampleRate, title)
            val peaks = AudioWaveformAndMetrics.extractWaveformPeaks(pcm.samplesStereo, 72)
            AppResult.Success(
                BeatSyncAnalysis(
                    audioUri = audioUri.toString(),
                    audioTitle = title,
                    durationMs = report.durationMs,
                    bpm = report.estimatedBpm,
                    bpmConfidence = report.bpmConfidence,
                    beatTimestampsMs = report.beatTimestampsMs,
                    rhythmLabelAr = report.rhythmMeterLabel,
                    waveformPeaks = peaks,
                    syncMode = BeatSyncMode.AUTO
                )
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("تعذر تحليل الإيقاع من الملف الصوتي: ${t.localizedMessage ?: "صيغة غير مدعومة"}", t)
        }
    }

    /**
     * Computes startMs & durationMs pairs for [itemCount] clips locked onto detected beat timestamps.
     */
    fun computeBeatSyncedSlots(
        itemCount: Int,
        analysis: BeatSyncAnalysis,
        fallbackClipMs: Long = 3000L
    ): List<Pair<Long, Long>> {
        if (itemCount <= 0) return emptyList()
        val beats = analysis.beatTimestampsMs
        if (beats.size < 2) {
            return List(itemCount) { idx -> (idx * fallbackClipMs) to fallbackClipMs }
        }

        val beatsPerCut = when (analysis.syncMode) {
            BeatSyncMode.AUTO -> when {
                analysis.bpm >= 128f -> 4
                analysis.bpm >= 95f -> 2
                else -> 1
            }
            BeatSyncMode.CALM -> 4
            BeatSyncMode.FAST -> 1
            BeatSyncMode.MANUAL -> analysis.manualBeatsPerCut.coerceIn(1, 16)
        }
        val offset = if (analysis.syncMode == BeatSyncMode.MANUAL) analysis.manualOffsetMs else 0L

        val cutPoints = mutableListOf<Long>()
        var cursorBeatIdx = 0
        cutPoints.add((beats.first() + offset).coerceAtLeast(0L))
        while (cutPoints.size <= itemCount) {
            cursorBeatIdx += beatsPerCut
            val ts = if (cursorBeatIdx < beats.size) {
                (beats[cursorBeatIdx] + offset).coerceAtLeast(cutPoints.last() + 500L)
            } else {
                val avgBeatMs = if (analysis.bpm > 10f) (60_000f / analysis.bpm).roundToInt().toLong() else 550L
                cutPoints.last() + (avgBeatMs * beatsPerCut).coerceAtLeast(700L)
            }
            cutPoints.add(ts)
        }
        return (0 until itemCount).map { i ->
            val start = cutPoints[i]
            val dur = (cutPoints[i + 1] - start).coerceAtLeast(600L)
            start to dur
        }
    }
}

object ShortVideoReframeAndBatchExporter {

    suspend fun detectFocusPoint(
        context: Context,
        videoUri: Uri,
        timestampMs: Long
    ): Pair<Float, Float> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, videoUri)
            val raw = retriever.getFrameAtTime(timestampMs.coerceAtLeast(0L) * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: return@withContext 0.5f to 0.45f
            val rgb565 = raw.copy(Bitmap.Config.RGB_565, false)
            if (rgb565 != null) {
                val faces = arrayOfNulls<FaceDetector.Face>(2)
                val found = FaceDetector(rgb565.width, rgb565.height, 2).findFaces(rgb565, faces)
                if (found > 0 && faces[0] != null) {
                    val mid = android.graphics.PointF()
                    faces[0]!!.getMidPoint(mid)
                    val fx = (mid.x / rgb565.width).coerceIn(0.15f, 0.85f)
                    val fy = (mid.y / rgb565.height).coerceIn(0.15f, 0.85f)
                    rgb565.recycle()
                    raw.recycle()
                    return@withContext fx to fy
                }
                rgb565.recycle()
            }
            val scaled = Bitmap.createScaledBitmap(raw, 160, 90, true)
            val sal = AutoMontageMath.computeSaliencyCenter(scaled)
            if (scaled !== raw) scaled.recycle()
            raw.recycle()
            sal
        } catch (_: Throwable) {
            0.5f to 0.45f
        } finally {
            runCatching { retriever.release() }
        }
    }

    suspend fun exportShortBatch(
        candidates: List<ShortClipCandidate>,
        musicAsset: CreatorAudioAsset?,
        exporter: MultiTrackVideoExporter,
        onItemProgress: (index: Int, total: Int, title: String, itemProgress: Float) -> Unit
    ): AppResult<List<File>> {
        val selected = candidates.filter { it.selectedForBatch }
        if (selected.isEmpty()) return AppResult.Error("حدد مقطعاً قصيراً واحداً على الأقل للتصدير الجماعي.")
        val outputs = mutableListOf<File>()
        for ((idx, item) in selected.withIndex()) {
            val project = buildSingleShortProject(item, musicAsset)
            when (val res = exporter.exportProject(project) { p ->
                onItemProgress(idx + 1, selected.size, item.title, p)
            }) {
                is AppResult.Error -> return res
                is AppResult.Success -> outputs.add(res.data)
            }
        }
        return AppResult.Success(outputs)
    }

    fun buildSingleShortProject(
        candidate: ShortClipCandidate,
        musicAsset: CreatorAudioAsset?
    ): MultiTrackProjectState {
        var state = MultiTrackTimelinePlanner.createDefaultProject("Short: ${candidate.title}")
            .copy(canvasWidth = 1080, canvasHeight = 1920, fps = 30)

        // Offset visual center inversely to ROI focus so key region stays centered in 9:16
        val shiftedX = (0.5f + (0.5f - candidate.focusX) * 0.75f).coerceIn(0.15f, 0.85f)
        val shiftedY = (0.5f + (0.5f - candidate.focusY) * 0.45f).coerceIn(0.20f, 0.80f)

        val clip = MultiTrackClip(
            id = UUID.randomUUID().toString(),
            trackId = "track_main_video",
            title = candidate.title,
            mediaUri = candidate.sourceUri,
            isImage = false,
            startTimeMs = 0L,
            durationMs = candidate.durationMs,
            sourceDurationMs = max(candidate.endMs, candidate.durationMs),
            trimStartMs = candidate.startMs,
            trimEndMs = candidate.endMs,
            hasAudio = true,
            compositing = ClipCompositingConfig(
                posX = shiftedX,
                posY = shiftedY,
                scale = 1.18f
            )
        )
        state = MultiTrackTimelinePlanner.addClipToTrack(state, TimelineTrackKind.MAIN_VIDEO, clip)

        if (candidate.headline.isNotBlank()) {
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.TEXTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_texts",
                    title = "عنوان Short",
                    startTimeMs = 0L,
                    durationMs = min(3500L, candidate.durationMs),
                    textContent = candidate.headline,
                    compositing = ClipCompositingConfig(
                        posX = 0.5f,
                        posY = 0.16f,
                        shapeKind = CompositingShapeKind.PILL_BADGE,
                        fontSizeSp = 34f
                    )
                )
            )
        }
        if (candidate.subtitleText.isNotBlank()) {
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.SUBTITLES,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_subtitles",
                    title = "ترجمة",
                    startTimeMs = 200L,
                    durationMs = (candidate.durationMs - 200L).coerceAtLeast(600L),
                    textContent = candidate.subtitleText,
                    compositing = ClipCompositingConfig(
                        posX = 0.5f,
                        posY = 0.84f,
                        maskShape = CompositingMaskShape.NONE,
                        fontSizeSp = 28f
                    )
                )
            )
        }
        if (musicAsset != null) {
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.MUSIC,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_music",
                    title = musicAsset.title,
                    mediaUri = musicAsset.uri,
                    startTimeMs = 0L,
                    durationMs = candidate.durationMs,
                    sourceDurationMs = musicAsset.durationMs.coerceAtLeast(candidate.durationMs),
                    trimStartMs = 0L,
                    trimEndMs = candidate.durationMs,
                    volume = 0.65f,
                    hasAudio = true
                )
            )
        }
        return state
    }
}
