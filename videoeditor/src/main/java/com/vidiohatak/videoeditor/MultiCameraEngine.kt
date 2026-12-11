package com.vidiohatak.videoeditor

import android.content.Context
import android.net.Uri
import com.vidiohatak.audioeditor.AudioCapabilityInspector
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.MultiCameraAngleClip
import com.vidiohatak.domain.MultiCameraLayoutMode
import com.vidiohatak.domain.MultiCameraProjectConfig
import com.vidiohatak.domain.MultiCameraSwitchEvent
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.TimelineTrackKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

object MultiCameraEngine {

    /**
     * Computes actual acoustic offset between [referenceUri] and [candidateUri] via downsampled
     * RMS envelope normalized cross-correlation over up to the first 35 seconds.
     * Positive returned offset means candidate started AFTER reference and needs negative trim/earlier start.
     */
    suspend fun synchronizeByAudioCrossCorrelation(
        context: Context,
        referenceUri: Uri,
        candidateUri: Uri,
        stepMs: Int = 25,
        maxWindowMs: Long = 35_000L
    ): Pair<Long, Float> = withContext(Dispatchers.IO) {
        val sampleRate = 8_000
        val refPcm = runCatching {
            AudioCapabilityInspector.decodeToStereoPcm(
                context = context,
                sourceUri = referenceUri,
                trimStartMs = 0L,
                trimEndMs = maxWindowMs,
                targetSampleRate = sampleRate
            )
        }.getOrNull() ?: return@withContext (0L to 0f)

        val candPcm = runCatching {
            AudioCapabilityInspector.decodeToStereoPcm(
                context = context,
                sourceUri = candidateUri,
                trimStartMs = 0L,
                trimEndMs = maxWindowMs,
                targetSampleRate = sampleRate
            )
        }.getOrNull() ?: return@withContext (0L to 0f)

        val refEnv = buildRmsEnvelope(refPcm.samplesStereo, sampleRate, stepMs)
        val candEnv = buildRmsEnvelope(candPcm.samplesStereo, sampleRate, stepMs)
        computeEnvelopeCrossCorrelationOffsetMs(refEnv, candEnv, stepMs = stepMs)
    }

    fun buildRmsEnvelope(stereoPcm: ShortArray, sampleRate: Int, stepMs: Int = 25): FloatArray {
        val framesPerStep = ((sampleRate * stepMs) / 1000).coerceAtLeast(1)
        val totalFrames = stereoPcm.size / 2
        val bins = (totalFrames / framesPerStep).coerceAtLeast(1)
        val env = FloatArray(bins)
        for (b in 0 until bins) {
            val start = b * framesPerStep
            val end = min(totalFrames, start + framesPerStep)
            var sumSq = 0.0
            var count = 0
            for (f in start until end) {
                val sample = (stereoPcm[f * 2].toInt() + stereoPcm[f * 2 + 1].toInt()) * 0.5
                sumSq += sample * sample
                count++
            }
            env[b] = sqrt((sumSq / count.coerceAtLeast(1)).toFloat()) / 32768f
        }
        return env
    }

    /**
     * Pure DSP normalized cross-correlation on amplitude envelopes.
     * Positive lag => [candidateEnv] event happens [offsetMs] later than in [referenceEnv],
     * so aligning candidate to reference shifts candidate by [-offsetMs] (returned as syncOffsetMs).
     */
    fun computeEnvelopeCrossCorrelationOffsetMs(
        referenceEnv: FloatArray,
        candidateEnv: FloatArray,
        stepMs: Int = 25,
        maxLagMs: Long = 15_000L
    ): Pair<Long, Float> {
        if (referenceEnv.size < 8 || candidateEnv.size < 8) return 0L to 0f
        val minSize = min(referenceEnv.size, candidateEnv.size)
        val minOverlap = max(8, (minSize * 2) / 5)
        val maxLagSteps = (maxLagMs / stepMs.coerceAtLeast(1)).toInt()
            .coerceAtMost(minSize - minOverlap)
            .coerceAtLeast(1)

        var refSum = 0.0
        for (v in referenceEnv) refSum += v
        val refMean = (refSum / referenceEnv.size).toFloat()

        var candSum = 0.0
        for (v in candidateEnv) candSum += v
        val candMean = (candSum / candidateEnv.size).toFloat()

        var bestLag = 0
        var bestCorr = -1f
        for (lag in -maxLagSteps..maxLagSteps) {
            var dot = 0f
            var normRef = 0f
            var normCand = 0f
            var overlap = 0
            for (i in referenceEnv.indices) {
                val j = i + lag
                if (j in candidateEnv.indices) {
                    val rv = referenceEnv[i] - refMean
                    val cv = candidateEnv[j] - candMean
                    dot += rv * cv
                    normRef += rv * rv
                    normCand += cv * cv
                    overlap++
                }
            }
            if (overlap < minOverlap || normRef <= 1e-5f || normCand <= 1e-5f) continue
            val corr = dot / (sqrt(normRef) * sqrt(normCand))
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }
        val offsetMs = -bestLag.toLong() * stepMs.toLong()
        return offsetMs to bestCorr.coerceIn(0f, 1f)
    }

    /**
     * Optional timecode metadata estimation (never assumes clocks are exact — leaves user able to adjust manually).
     */
    fun estimateOffsetsByCreationTime(angles: List<MultiCameraAngleClip>): List<MultiCameraAngleClip> {
        val validTimes = angles.mapNotNull { it.creationTimeMs }
        if (validTimes.isEmpty()) return angles
        val earliest = validTimes.min()
        return angles.map { angle ->
            val ts = angle.creationTimeMs
            if (ts == null) angle else angle.copy(
                syncOffsetMs = -(ts - earliest).coerceIn(-60_000L, 60_000L),
                syncConfidence = 0.35f
            )
        }
    }

    /**
     * Builds a ready-to-preview & ready-to-export MultiTrackProjectState from synchronized angles
     * supporting angle switcher cuts, PiP, Split Screen, 2x2 Grid, and custom Layer Compositing
     * (masking, alpha, blend modes, chroma key, overlay & layer order).
     */
    fun buildMultiCameraProject(config: MultiCameraProjectConfig): MultiTrackProjectState {
        val ordered = config.angles.sortedBy { it.layerOrder }
        var project = MultiTrackTimelinePlanner.createDefaultProject(
            "مونتاج متعدد الكاميرات (${config.layoutMode.labelAr})"
        )
        if (ordered.isEmpty()) return project

        val primaryAudioId = config.primaryAudioAngleId ?: ordered.first().id
        val maxTimelineMs = ordered.maxOf { (it.durationMs + it.syncOffsetMs).coerceAtLeast(2_000L) }
            .coerceIn(2_000L, 600_000L)

        when (config.layoutMode) {
            MultiCameraLayoutMode.SINGLE_SWITCHER -> {
                val sortedEvents = if (config.switchEvents.isNotEmpty()) {
                    config.switchEvents.sortedBy { it.atTimelineMs }
                } else {
                    // Auto slice evenly if user hasn't dropped custom switches yet
                    val step = (maxTimelineMs / ordered.size.coerceAtLeast(1)).coerceAtLeast(1_500L)
                    ordered.mapIndexed { idx, angle ->
                        MultiCameraSwitchEvent(
                            id = UUID.randomUUID().toString(),
                            atTimelineMs = (idx * step).coerceAtMost(maxTimelineMs - 500L),
                            activeAngleId = angle.id
                        )
                    }
                }

                val mainClips = mutableListOf<MultiTrackClip>()
                for (i in sortedEvents.indices) {
                    val ev = sortedEvents[i]
                    val nextStart = sortedEvents.getOrNull(i + 1)?.atTimelineMs ?: maxTimelineMs
                    val segDur = (nextStart - ev.atTimelineMs).coerceAtLeast(400L)
                    val angle = ordered.firstOrNull { it.id == ev.activeAngleId } ?: ordered.first()
                    val srcStart = (ev.atTimelineMs - angle.syncOffsetMs).coerceIn(0L, (angle.durationMs - 400L).coerceAtLeast(0L))
                    val available = (angle.durationMs - srcStart).coerceAtLeast(400L)
                    val cutDur = min(segDur, available)
                    mainClips.add(
                        MultiTrackClip(
                            id = UUID.randomUUID().toString(),
                            trackId = "track_main_video",
                            title = angle.angleLabel,
                            mediaUri = angle.uriString,
                            isImage = false,
                            startTimeMs = ev.atTimelineMs,
                            durationMs = cutDur,
                            sourceDurationMs = angle.durationMs,
                            trimStartMs = srcStart,
                            trimEndMs = srcStart + cutDur,
                            volume = if (config.usePrimaryAudioOnly) 0f else angle.volume,
                            hasAudio = !config.usePrimaryAudioOnly && !angle.isMuted,
                            compositing = angle.compositing
                        )
                    )
                }

                val primaryAngle = ordered.firstOrNull { it.id == primaryAudioId } ?: ordered.first()
                val origAudioClips = if (config.usePrimaryAudioOnly && !primaryAngle.isMuted) {
                    val startDelay = primaryAngle.syncOffsetMs.coerceAtLeast(0L)
                    val trimIn = (-primaryAngle.syncOffsetMs).coerceAtLeast(0L)
                    val audioDur = (primaryAngle.durationMs - trimIn).coerceAtLeast(500L)
                    listOf(
                        MultiTrackClip(
                            id = UUID.randomUUID().toString(),
                            trackId = "track_original_audio",
                            title = "صوت ${primaryAngle.angleLabel}",
                            mediaUri = primaryAngle.uriString,
                            isImage = false,
                            startTimeMs = startDelay,
                            durationMs = audioDur,
                            sourceDurationMs = primaryAngle.durationMs,
                            trimStartMs = trimIn,
                            trimEndMs = trimIn + audioDur,
                            volume = primaryAngle.volume,
                            hasAudio = true
                        )
                    )
                } else emptyList()

                project = project.copy(
                    tracks = project.tracks.map { t ->
                        when (t.kind) {
                            TimelineTrackKind.MAIN_VIDEO -> t.copy(clips = mainClips)
                            TimelineTrackKind.ORIGINAL_AUDIO -> t.copy(clips = origAudioClips)
                            else -> t
                        }
                    }
                )
            }

            else -> {
                val layoutConfigs = resolveLayoutCompositing(config.layoutMode, ordered)
                val baseAngle = ordered.first()
                val baseComp = layoutConfigs[0]
                val overlayClips = mutableListOf<MultiTrackClip>()

                // Put angles on overlay tracks when custom canvas compositing / split / grid is needed
                val baseStart = baseAngle.syncOffsetMs.coerceAtLeast(0L)
                val baseTrimIn = (-baseAngle.syncOffsetMs).coerceAtLeast(0L)
                val baseDur = (baseAngle.durationMs - baseTrimIn).coerceAtLeast(500L)

                val mainClip = MultiTrackClip(
                    id = baseAngle.id,
                    trackId = "track_main_video",
                    title = baseAngle.angleLabel,
                    mediaUri = baseAngle.uriString,
                    isImage = false,
                    startTimeMs = baseStart,
                    durationMs = baseDur,
                    sourceDurationMs = baseAngle.durationMs,
                    trimStartMs = baseTrimIn,
                    trimEndMs = baseTrimIn + baseDur,
                    volume = baseAngle.volume,
                    hasAudio = !baseAngle.isMuted,
                    compositing = baseComp
                )

                // Note: If base angle uses split/grid mask/custom transform, duplicate it onto overlay so backdrop stays clean and masked split renders accurately
                if (config.layoutMode != MultiCameraLayoutMode.PICTURE_IN_PICTURE &&
                    (baseComp.posX != 0.5f ||
                        baseComp.posY != 0.5f ||
                        baseComp.scale != 1f ||
                        abs(baseComp.rotationDeg) > 0.5f ||
                        baseComp.opacity < 0.99f ||
                        baseComp.blendMode != com.vidiohatak.domain.CompositingBlendMode.NORMAL ||
                        baseComp.maskShape != CompositingMaskShape.NONE ||
                        baseComp.chromaKeyEnabled)
                ) {
                    overlayClips.add(mainClip.copy(id = "ov_${baseAngle.id}", trackId = "track_overlay_video", hasAudio = false))
                }

                for (idx in 1 until ordered.size) {
                    val angle = ordered[idx]
                    val comp = layoutConfigs[idx]
                    val startMs = angle.syncOffsetMs.coerceAtLeast(0L)
                    val trimIn = (-angle.syncOffsetMs).coerceAtLeast(0L)
                    val durMs = (angle.durationMs - trimIn).coerceAtLeast(500L)
                    overlayClips.add(
                        MultiTrackClip(
                            id = angle.id,
                            trackId = "track_overlay_video",
                            title = angle.angleLabel,
                            mediaUri = angle.uriString,
                            isImage = false,
                            startTimeMs = startMs,
                            durationMs = durMs,
                            sourceDurationMs = angle.durationMs,
                            trimStartMs = trimIn,
                            trimEndMs = trimIn + durMs,
                            volume = if (config.usePrimaryAudioOnly) 0f else angle.volume,
                            hasAudio = !config.usePrimaryAudioOnly && !angle.isMuted,
                            compositing = comp
                        )
                    )
                }

                val useMainForBase = overlayClips.none { it.id == "ov_${baseAngle.id}" }
                project = project.copy(
                    tracks = project.tracks.map { t ->
                        when (t.kind) {
                            TimelineTrackKind.MAIN_VIDEO -> t.copy(
                                clips = if (useMainForBase) listOf(mainClip) else emptyList()
                            )
                            TimelineTrackKind.OVERLAY_VIDEO -> t.copy(clips = overlayClips)
                            TimelineTrackKind.ORIGINAL_AUDIO -> if (!useMainForBase && !baseAngle.isMuted) {
                                t.copy(
                                    clips = listOf(
                                        mainClip.copy(id = "aud_${baseAngle.id}", trackId = "track_original_audio", hasAudio = true)
                                    )
                                )
                            } else t
                            else -> t
                        }
                    }
                )
            }
        }
        return project
    }

    fun resolveLayoutCompositing(
        layoutMode: MultiCameraLayoutMode,
        angles: List<MultiCameraAngleClip>
    ): List<ClipCompositingConfig> {
        return angles.mapIndexed { idx, angle ->
            when (layoutMode) {
                MultiCameraLayoutMode.SINGLE_SWITCHER -> angle.compositing
                MultiCameraLayoutMode.CUSTOM_LAYERS -> angle.compositing
                MultiCameraLayoutMode.PICTURE_IN_PICTURE -> {
                    if (idx == 0) ClipCompositingConfig(posX = 0.5f, posY = 0.5f, scale = 1.0f, opacity = 1.0f)
                    else {
                        val cornerX = if (idx % 2 == 1) 0.77f else 0.23f
                        val cornerY = if (idx <= 1) 0.24f else 0.76f
                        angle.compositing.copy(
                            posX = cornerX,
                            posY = cornerY,
                            scale = 0.34f,
                            maskShape = if (angle.compositing.maskShape == CompositingMaskShape.NONE) {
                                CompositingMaskShape.ROUNDED_CARD
                            } else angle.compositing.maskShape
                        )
                    }
                }
                MultiCameraLayoutMode.SPLIT_HORIZONTAL -> {
                    val isRight = idx % 2 == 1
                    angle.compositing.copy(
                        posX = if (isRight) 0.75f else 0.25f,
                        posY = 0.5f,
                        scale = 0.5f,
                        maskShape = CompositingMaskShape.RECTANGLE
                    )
                }
                MultiCameraLayoutMode.SPLIT_VERTICAL -> {
                    val isBottom = idx % 2 == 1
                    angle.compositing.copy(
                        posX = 0.5f,
                        posY = if (isBottom) 0.75f else 0.25f,
                        scale = 0.5f,
                        maskShape = CompositingMaskShape.RECTANGLE
                    )
                }
                MultiCameraLayoutMode.GRID_2X2 -> {
                    val col = idx % 2
                    val row = (idx / 2) % 2
                    angle.compositing.copy(
                        posX = if (col == 0) 0.25f else 0.75f,
                        posY = if (row == 0) 0.25f else 0.75f,
                        scale = 0.48f,
                        maskShape = CompositingMaskShape.ROUNDED_CARD
                    )
                }
            }
        }
    }
}
