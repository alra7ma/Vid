package com.vidiohatak.photostudio

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.CinematicLookPreset
import com.vidiohatak.domain.PhotoTransitionType
import com.vidiohatak.domain.SlideshowProjectState
import com.vidiohatak.domain.TextOverlayAnimation
import com.vidiohatak.domain.TextOverlayItem
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.domain.VideoVisualEffectsConfig
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.videoeditor.BlurBackgroundGlEffect
import com.vidiohatak.videoeditor.StudioOverlayBuilder
import com.vidiohatak.videoeditor.StudioVisualGlEffect
import com.vidiohatak.videoeditor.TransitionMatrixEffect
import com.vidiohatak.videoeditor.TransitionShaderEffect
import com.vidiohatak.videoeditor.VolumeGainAudioProcessor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

object SlideshowSyncMath {

    fun computeSyncedPhotoDurationMs(audioDurationMs: Long, slideCount: Int): Long {
        if (slideCount <= 0 || audioDurationMs <= 0L) return 3000L
        return (audioDurationMs / slideCount.toLong()).coerceIn(1000L, 20_000L)
    }

    fun mapToVideoTransition(type: PhotoTransitionType): VideoTransitionType {
        return when (type) {
            PhotoTransitionType.NONE -> VideoTransitionType.NONE
            PhotoTransitionType.FADE -> VideoTransitionType.FADE_IN
            PhotoTransitionType.DISSOLVE -> VideoTransitionType.DISSOLVE
            PhotoTransitionType.ZOOM -> VideoTransitionType.ZOOM
            PhotoTransitionType.SLIDE -> VideoTransitionType.SLIDE
            PhotoTransitionType.PAN -> VideoTransitionType.PUSH
            PhotoTransitionType.BLUR -> VideoTransitionType.BLUR_TRANSITION
            PhotoTransitionType.SMOOTH_TRANSITION -> VideoTransitionType.SMOOTH_TRANSITION
        }
    }
}

@OptIn(UnstableApi::class)
class PhotoToVideoEngine(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    fun buildComposition(project: SlideshowProjectState): Composition {
        val ratio = project.aspectPreset.ratio ?: (9f / 16f)
        val (canvasW, canvasH) = DeviceCapabilityInspector.resolveDimensions(project.resolution, ratio)
        val totalMs = project.totalDurationMs.coerceAtLeast(1000L)

        var cursorMs = 0L
        val captionOverlays = mutableListOf<TextOverlayItem>()

        val slideItems = project.slides.mapIndexed { index, slide ->
            val slideDurMs = (if (project.useUnifiedDuration) project.unifiedDurationMs else slide.durationMs)
                .coerceIn(1000L, 30_000L)

            if (slide.captionText.isNotBlank()) {
                captionOverlays.add(
                    TextOverlayItem(
                        id = "cap_${slide.id}",
                        text = slide.captionText,
                        startMs = cursorMs,
                        endMs = cursorMs + slideDurMs,
                        enterAnimation = TextOverlayAnimation.FADE,
                        exitAnimation = TextOverlayAnimation.FADE,
                        isRtl = true
                    )
                )
            }
            cursorMs += slideDurMs

            val transType = if (project.useUnifiedTransition) project.unifiedTransition else slide.transitionToNext
            val transDurMs = if (project.useUnifiedTransition) project.unifiedTransitionDurationMs else slide.transitionDurationMs
            val mappedTransition = SlideshowSyncMath.mapToVideoTransition(transType)
            val slideDurUs = slideDurMs * 1000L
            val transUs = (transDurMs.coerceIn(250L, 2500L) * 1000L).coerceAtMost(slideDurUs / 2L)

            val effects = mutableListOf<Effect>()
            // 1. Normalize aspect ratio with crisp centered foreground + blurred background fill
            effects.add(BlurBackgroundGlEffect(targetAspectRatio = ratio, targetResolutionHeight = canvasH))
            // 2. Ken Burns smooth zoom/pan
            if (slide.kenBurns.type != com.vidiohatak.domain.KenBurnsEffectType.NONE) {
                effects.add(KenBurnsMatrixEffect(slide.kenBurns, slideDurUs))
            }
            // 3. Photo transitions (in / out)
            if (mappedTransition != VideoTransitionType.NONE) {
                val outType = if (index < project.slides.lastIndex) mappedTransition else VideoTransitionType.FADE_OUT
                effects.add(
                    TransitionMatrixEffect(
                        clipDurationUs = slideDurUs,
                        inType = mappedTransition,
                        inDurationUs = transUs,
                        outType = outType,
                        outDurationUs = transUs
                    )
                )
                val shader = TransitionShaderEffect(
                    clipDurationUs = slideDurUs,
                    inType = mappedTransition,
                    inDurationUs = transUs,
                    outType = outType,
                    outDurationUs = transUs
                )
                if (!shader.isNoOp(canvasW, canvasH)) {
                    effects.add(shader)
                }
            }

            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(slide.sourceUri))
                .setImageDurationMs(slideDurMs)
                .build()

            EditedMediaItem.Builder(mediaItem)
                .setFrameRate(30)
                .setRemoveAudio(true)
                .setDurationUs(slideDurUs)
                .setEffects(Effects(emptyList(), effects))
                .build()
        }

        val sequences = mutableListOf<EditedMediaItemSequence>()
        sequences.add(
            EditedMediaItemSequence.Builder(slideItems)
                .experimentalSetForceAudioTrack(true)
                .build()
        )

        // Background Music Sequence (with trim, loop, fade in/out, and voiceover ducking!)
        val musicUri = project.music.uri
        if (!musicUri.isNullOrBlank()) {
            val musicItemBuilder = MediaItem.Builder().setUri(Uri.parse(musicUri))
            if (project.music.trimEndMs > project.music.trimStartMs) {
                musicItemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(project.music.trimStartMs.coerceAtLeast(0L))
                        .setEndPositionMs(project.music.trimEndMs)
                        .build()
                )
            }
            val musicProcessors = listOf<AudioProcessor>(
                SlideshowMusicAudioProcessor(
                    totalTimelineMs = totalMs,
                    baseVolume = project.music.volume,
                    fadeInMs = project.music.fadeInMs,
                    fadeOutMs = project.music.fadeOutMs,
                    voiceovers = project.voiceovers
                ),
                stereoMixProcessor()
            )
            val musicEdited = EditedMediaItem.Builder(musicItemBuilder.build())
                .setRemoveVideo(true)
                .setEffects(Effects(musicProcessors, emptyList()))
                .build()
            sequences.add(
                EditedMediaItemSequence.Builder(listOf(musicEdited))
                    .setIsLooping(project.music.loop)
                    .build()
            )
        }

        // Multi-track Voiceover Sequences (each timed at exact startMs with independent volume)
        for (vo in project.voiceovers) {
            val voiceProcessors = mutableListOf<AudioProcessor>()
            if (kotlin.math.abs(vo.volume - 1f) > 0.02f) {
                voiceProcessors.add(VolumeGainAudioProcessor(vo.volume))
            }
            voiceProcessors.add(stereoMixProcessor())
            val voEdited = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(vo.uri)))
                .setRemoveVideo(true)
                .setEffects(Effects(voiceProcessors, emptyList()))
                .build()
            val voSeq = EditedMediaItemSequence.Builder(emptyList())
            val startUs = vo.startMs.coerceAtLeast(0L) * 1000L
            if (startUs > 0L) voSeq.addGap(startUs)
            voSeq.addItem(voEdited)
            sequences.add(voSeq.build())
        }

        val globalEffects = mutableListOf<Effect>()
        if (project.template.visualLook != CinematicLookPreset.NONE) {
            globalEffects.add(
                StudioVisualGlEffect(VideoVisualEffectsConfig(cinematicLook = project.template.visualLook))
            )
        }
        StudioOverlayBuilder.buildOverlayEffectOrNull(
            context = context,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            textOverlays = captionOverlays,
            watermark = com.vidiohatak.domain.WatermarkConfig(enabled = false)
        )?.let { globalEffects.add(it) }

        return Composition.Builder(sequences)
            .setEffects(Effects(emptyList(), globalEffects))
            .build()
    }

    private fun stereoMixProcessor(): ChannelMixingAudioProcessor {
        return ChannelMixingAudioProcessor().apply {
            for (inChannels in 1..8) {
                runCatching {
                    putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(inChannels, 2))
                }
            }
        }
    }

    suspend fun exportSlideshow(
        project: SlideshowProjectState,
        outputPrefix: String = "photo_video",
        onProgress: (Float) -> Unit = {}
    ): AppResult<File> = withContext(Dispatchers.Main) {
        if (project.slides.isEmpty()) {
            return@withContext AppResult.Error("أضف صورة واحدة على الأقل لإنشاء الفيديو.")
        }
        val outFile = storageManager.createExportFile(outputPrefix, "mp4")
        val composition = try {
            buildComposition(project)
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            return@withContext AppResult.Error("تعذر تجهيز عرض الصور: ${t.localizedMessage ?: "خطأ"}", t)
        }

        var finished = false
        val resultHolder = arrayOfNulls<AppResult<File>>(1)
        var transformer: Transformer? = null

        try {
            val created = Transformer.Builder(context)
                .setLooper(Looper.getMainLooper())
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        finished = true
                        resultHolder[0] = AppResult.Success(outFile)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        finished = true
                        runCatching { outFile.delete() }
                        resultHolder[0] = AppResult.Error(
                            exportException.localizedMessage ?: "تعذر تصدير فيديو الصور",
                            exportException
                        )
                    }
                })
                .build()
            transformer = created
            created.start(composition, outFile.absolutePath)
            val holder = ProgressHolder()

            while (!finished && isActive) {
                val state = created.getProgress(holder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress((holder.progress / 100f).coerceIn(0f, 0.99f))
                }
                delay(140L)
            }
            if (!isActive && !finished) {
                runCatching { created.cancel() }
                runCatching { outFile.delete() }
                return@withContext AppResult.Error("تم إلغاء التصدير.")
            }
            onProgress(1f)
            resultHolder[0] ?: AppResult.Error("تعذر إتمام التصدير")
        } catch (t: Throwable) {
            runCatching { transformer?.cancel() }
            runCatching { outFile.delete() }
            AppResult.Error("فشل تصدير فيديو الصور: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }
}
