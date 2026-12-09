package com.vidiohatak.videoeditor

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SpeedChangingAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.StudioTimelineClip
import com.vidiohatak.domain.VideoStudioProjectState
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(UnstableApi::class)
class VideoStudioEngine(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {
    fun buildComposition(project: VideoStudioProjectState): Composition {
        val clips = project.clips
        val firstVideo = clips.firstOrNull { !it.isImage && it.width > 0 && it.height > 0 }
        val baseWidth = firstVideo?.width ?: 1280
        val baseHeight = firstVideo?.height ?: 720
        val (canvasW, canvasH) = TransformMath.computeOutputDimensions(
            config = project.transform,
            fallbackWidth = baseWidth,
            fallbackHeight = baseHeight
        )
        val targetFps = project.transform.targetFps.coerceIn(15, 60)

        val videoSequenceItems = clips.map { clip ->
            buildEditedClip(
                clip = clip,
                project = project,
                targetCanvasW = canvasW,
                targetCanvasH = canvasH,
                targetFps = targetFps
            )
        }

        val sequences = mutableListOf<EditedMediaItemSequence>()
        val primarySeq = EditedMediaItemSequence.Builder(videoSequenceItems)
            .experimentalSetForceAudioTrack(true)
            .build()
        sequences.add(primarySeq)

        // Optional Background Music Sequence
        val musicUriStr = project.audio.musicUri
        if (!musicUriStr.isNullOrBlank()) {
            val musicProcessors = mutableListOf<AudioProcessor>()
            if (kotlin.math.abs(project.audio.musicVolume - 1f) > 0.02f) {
                musicProcessors.add(VolumeGainAudioProcessor(project.audio.musicVolume))
            }
            musicProcessors.add(stereoNormalizationProcessor())
            val musicItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(musicUriStr)))
                .setRemoveVideo(true)
                .setEffects(Effects(musicProcessors, emptyList()))
                .build()
            val musicSeq = EditedMediaItemSequence.Builder(listOf(musicItem))
                .setIsLooping(project.audio.loopMusic)
                .build()
            sequences.add(musicSeq)
        }

        // Optional Voiceover Sequence (timed with optional leading gap)
        val voiceUriStr = project.audio.voiceoverUri
        if (!voiceUriStr.isNullOrBlank()) {
            val voiceProcessors = mutableListOf<AudioProcessor>()
            if (kotlin.math.abs(project.audio.voiceoverVolume - 1f) > 0.02f) {
                voiceProcessors.add(VolumeGainAudioProcessor(project.audio.voiceoverVolume))
            }
            voiceProcessors.add(stereoNormalizationProcessor())
            val voiceItem = EditedMediaItem.Builder(MediaItem.fromUri(Uri.parse(voiceUriStr)))
                .setRemoveVideo(true)
                .setEffects(Effects(voiceProcessors, emptyList()))
                .build()
            val voiceSeqBuilder = EditedMediaItemSequence.Builder(emptyList())
            val startUs = project.audio.voiceoverStartMs.coerceAtLeast(0L) * 1000L
            if (startUs > 0L) {
                voiceSeqBuilder.addGap(startUs)
            }
            voiceSeqBuilder.addItem(voiceItem)
            sequences.add(voiceSeqBuilder.build())
        }

        // Composition-wide Visual Effects + Text Overlays + Optional Watermark
        val globalVideoEffects = mutableListOf<Effect>()
        if (project.visualEffects.hasActiveEffects) {
            globalVideoEffects.add(StudioVisualGlEffect(project.visualEffects))
        }
        StudioOverlayBuilder.buildOverlayEffectOrNull(
            context = context,
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            textOverlays = project.textOverlays,
            watermark = project.watermark
        )?.let { overlayEffect ->
            globalVideoEffects.add(overlayEffect)
        }

        return Composition.Builder(sequences)
            .setEffects(Effects(emptyList(), globalVideoEffects))
            .build()
    }

    private fun buildEditedClip(
        clip: StudioTimelineClip,
        project: VideoStudioProjectState,
        targetCanvasW: Int,
        targetCanvasH: Int,
        targetFps: Int
    ): EditedMediaItem {
        val uri = Uri.parse(clip.sourceUri)
        val mediaItemBuilder = MediaItem.Builder().setUri(uri)
        if (clip.isImage) {
            mediaItemBuilder.setImageDurationMs(clip.outputDurationMs.coerceIn(400L, 60_000L))
        } else {
            val start = clip.trimStartMs.coerceAtLeast(0L)
            val end = clip.trimEndMs.coerceAtLeast(start + 250L)
            if (start > 0L || end < clip.sourceDurationMs) {
                mediaItemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(start)
                        .setEndPositionMs(end)
                        .build()
                )
            }
        }

        val audioProcessors = mutableListOf<AudioProcessor>()
        val videoEffects = mutableListOf<Effect>()

        // Normalize resolution/dimensions & apply crop/rotate/flip/aspect/fit/blur-background
        val clipW = if (clip.width > 0) clip.width else targetCanvasW
        val clipH = if (clip.height > 0) clip.height else targetCanvasH
        videoEffects.addAll(
            StudioTransformEffectBuilder.buildClipTransformEffects(
                transform = project.transform,
                clipWidth = clipW,
                clipHeight = clipH
            )
        )
        // Ensure consistent dimensions across heterogeneous clips when merging if no explicit aspect preset forced a size
        if (project.transform.targetResolutionHeight <= 0 &&
            project.transform.aspectPreset == com.vidiohatak.domain.VideoAspectPreset.ORIGINAL &&
            project.clips.size > 1
        ) {
            videoEffects.add(Presentation.createForWidthAndHeight(targetCanvasW, targetCanvasH, Presentation.LAYOUT_SCALE_TO_FIT))
        }

        // Speed & Curves (for videos) — keep video & audio in sync
        val removeAudio = clip.isImage || !clip.hasAudio || project.audio.muteOriginal
        if (!clip.isImage) {
            val speedProvider = CurveSpeedProvider(
                config = clip.speedConfig,
                clipDurationUs = clip.trimmedSourceDurationMs * 1000L
            )
            if (!speedProvider.isIdentity()) {
                videoEffects.add(SpeedChangeEffect(speedProvider))
                if (!removeAudio) {
                    audioProcessors.add(SpeedChangingAudioProcessor(speedProvider))
                }
            }
        }

        // Transitions
        val clipOutUs = clip.outputDurationMs.coerceAtLeast(250L) * 1000L
        val inDurUs = (clip.transitionInDurationMs.coerceIn(200L, 3000L) * 1000L).coerceAtMost(clipOutUs / 2L)
        val outDurUs = (clip.transitionOutDurationUs(clipOutUs))
        if (clip.transitionIn != VideoTransitionType.NONE || clip.transitionOut != VideoTransitionType.NONE) {
            videoEffects.add(
                TransitionMatrixEffect(
                    clipDurationUs = clipOutUs,
                    inType = clip.transitionIn,
                    inDurationUs = inDurUs,
                    outType = clip.transitionOut,
                    outDurationUs = outDurUs
                )
            )
            val shaderEffect = TransitionShaderEffect(
                clipDurationUs = clipOutUs,
                inType = clip.transitionIn,
                inDurationUs = inDurUs,
                outType = clip.transitionOut,
                outDurationUs = outDurUs
            )
            if (!shaderEffect.isNoOp(targetCanvasW, targetCanvasH)) {
                videoEffects.add(shaderEffect)
            }
        }

        if (!removeAudio) {
            if (kotlin.math.abs(project.audio.originalVolume - 1f) > 0.02f) {
                audioProcessors.add(VolumeGainAudioProcessor(project.audio.originalVolume))
            }
            audioProcessors.add(stereoNormalizationProcessor())
        }

        val itemBuilder = EditedMediaItem.Builder(mediaItemBuilder.build())
            .setFrameRate(targetFps)
            .setRemoveAudio(removeAudio)
            .setEffects(Effects(audioProcessors, videoEffects))

        if (clip.isImage) {
            itemBuilder.setDurationUs(clip.outputDurationMs.coerceIn(400L, 60_000L) * 1000L)
        }
        return itemBuilder.build()
    }

    private fun StudioTimelineClip.transitionOutDurationUs(clipOutUs: Long): Long {
        return (transitionOutDurationMs.coerceIn(200L, 3000L) * 1000L).coerceAtMost(clipOutUs / 2L)
    }

    private fun stereoNormalizationProcessor(): ChannelMixingAudioProcessor {
        return ChannelMixingAudioProcessor().apply {
            for (inChannels in 1..8) {
                runCatching {
                    putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(inChannels, 2))
                }
            }
        }
    }

    suspend fun exportProject(
        project: VideoStudioProjectState,
        outputPrefix: String = "studio_export",
        onProgress: (Float) -> Unit = {}
    ): AppResult<File> = withContext(Dispatchers.Main) {
        if (project.clips.isEmpty()) {
            return@withContext AppResult.Error("الخط الزمني فارغ. أضف فيديو أو صورة واحدة على الأقل.")
        }

        val outFile = storageManager.createExportFile(outputPrefix, "mp4")
        val composition = try {
            buildComposition(project)
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            return@withContext AppResult.Error("تعذر تجهيز مشروع التصدير: ${t.localizedMessage ?: "خطأ"}", t)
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
                            exportException.localizedMessage ?: "فشل تصدير الفيديو النهائي",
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
                return@withContext AppResult.Error("تم إلغاء تصدير الفيديو.")
            }
            onProgress(1f)
            resultHolder[0] ?: AppResult.Error("تعذر إكمال التصدير")
        } catch (t: Throwable) {
            runCatching { transformer?.cancel() }
            runCatching { outFile.delete() }
            AppResult.Error("حدث خطأ أثناء التصدير: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    suspend fun mergeClips(
        clips: List<StudioTimelineClip>,
        outputPrefix: String = "merged_video",
        onProgress: (Float) -> Unit = {}
    ): AppResult<File> {
        if (clips.size < 2) {
            return AppResult.Error("اختر فيديوهين على الأقل للدمج.")
        }
        return exportProject(
            project = VideoStudioProjectState(
                projectName = "دمج مقاطع",
                clips = clips
            ),
            outputPrefix = outputPrefix,
            onProgress = onProgress
        )
    }
}
