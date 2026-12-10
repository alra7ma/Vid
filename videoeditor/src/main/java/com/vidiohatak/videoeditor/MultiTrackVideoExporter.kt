package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.HdrProcessingMode
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.TimelineTrack
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

@OptIn(UnstableApi::class)
class MultiTrackVideoExporter(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager
) {

    suspend fun exportProject(
        project: MultiTrackProjectState,
        onProgress: (Float) -> Unit = {}
    ): AppResult<File> = withContext(Dispatchers.Main) {
        val allClips = project.tracks.flatMap { it.clips }
        if (allClips.isEmpty()) {
            return@withContext AppResult.Error("الخط الزمني فارغ؛ أضف فيديو أو صورة أو عنصراً واحداً على الأقل.")
        }

        val outFile = storageManager.createExportFile("multitrack", "mp4")
        val tempBaseFile = File(storageManager.tempDir, "mt_base_${System.currentTimeMillis()}.png")
        val overlay = MultiTrackCompositeOverlay(
            context = context,
            project = project,
            canvasWidth = project.canvasWidth.coerceIn(480, 1920),
            canvasHeight = project.canvasHeight.coerceIn(360, 1920)
        )

        var transformer: Transformer? = null
        try {
            val composition = buildComposition(project, overlay, tempBaseFile)
            var isFinished = false
            var exportFailure: ExportException? = null

            val builder = Transformer.Builder(context)
            if (project.colorMaster.hdrMode == HdrProcessingMode.PRESERVE_HDR) {
                val hdrStatus = HdrCapabilitiesInspector.inspect(
                    context = context,
                    videoUri = project.tracks.firstOrNull { it.kind == TimelineTrackKind.MAIN_VIDEO }
                        ?.clips?.firstOrNull()?.mediaUri?.let(Uri::parse)
                )
                if (hdrStatus.sourceHasHdr && hdrStatus.deviceEncoderSupportsHdr10) {
                    builder.setVideoMimeType(androidx.media3.common.MimeTypes.VIDEO_H265)
                }
            }

            transformer = builder.addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    isFinished = true
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    exportFailure = exportException
                    isFinished = true
                }
            }).build()

            transformer.start(composition, outFile.absolutePath)
            val progressHolder = ProgressHolder()
            while (!isFinished && isActive) {
                val state = transformer.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress((progressHolder.progress / 100f).coerceIn(0f, 0.98f))
                }
                delay(160)
            }

            if (!isActive) {
                runCatching { transformer.cancel() }
                runCatching { outFile.delete() }
                throw CancellationException("تم إلغاء تصدير المحرر متعدد المسارات")
            }

            exportFailure?.let { ex ->
                runCatching { outFile.delete() }
                return@withContext AppResult.Error(
                    "تعذر تصدير المشروع متعدد المسارات: ${ex.localizedMessage ?: "خطأ في المعالجة"}",
                    ex
                )
            }

            if (!outFile.exists() || outFile.length() == 0L) {
                runCatching { outFile.delete() }
                return@withContext AppResult.Error("لم يتم إنشاء ملف الفيديو النهائي.")
            }

            onProgress(1f)
            AppResult.Success(outFile)
        } catch (ce: CancellationException) {
            runCatching { transformer?.cancel() }
            runCatching { outFile.delete() }
            throw ce
        } catch (t: Throwable) {
            runCatching { transformer?.cancel() }
            runCatching { outFile.delete() }
            AppResult.Error("فشل تصدير المشروع: ${t.localizedMessage ?: "خطأ غير متوقع"}", t)
        } finally {
            overlay.release()
            runCatching { if (tempBaseFile.exists()) tempBaseFile.delete() }
        }
    }

    private fun buildComposition(
        project: MultiTrackProjectState,
        overlay: MultiTrackCompositeOverlay,
        tempBaseFile: File
    ): Composition {
        val canvasW = project.canvasWidth.coerceIn(480, 1920)
        val canvasH = project.canvasHeight.coerceIn(360, 1920)
        val mainTrack = project.tracks.firstOrNull { it.kind == TimelineTrackKind.MAIN_VIDEO }
        val mainClips = if (mainTrack != null && mainTrack.isVisible) mainTrack.clips.sortedBy { it.startTimeMs } else emptyList()

        // Create clean canvas backdrop image for gaps or image/overlay-only timelines
        val bgBmp = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(10, 14, 22))
        }
        FileOutputStream(tempBaseFile).use { fos ->
            bgBmp.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        bgBmp.recycle()

        val primaryItems = mutableListOf<EditedMediaItem>()
        if (mainClips.isEmpty()) {
            val baseItem = EditedMediaItem.Builder(
                MediaItem.Builder()
                    .setUri(Uri.fromFile(tempBaseFile))
                    .setImageDurationMs(project.totalDurationMs.coerceIn(1000L, 120_000L))
                    .build()
            )
                .setFrameRate(project.fps.coerceIn(15, 60))
                .build()
            primaryItems.add(baseItem)
        } else {
            var cursorMs = 0L
            for (clip in mainClips) {
                if (clip.startTimeMs > cursorMs + 50L) {
                    val gapDur = (clip.startTimeMs - cursorMs).coerceAtLeast(100L)
                    primaryItems.add(
                        EditedMediaItem.Builder(
                            MediaItem.Builder()
                                .setUri(Uri.fromFile(tempBaseFile))
                                .setImageDurationMs(gapDur)
                                .build()
                        ).setFrameRate(project.fps.coerceIn(15, 60)).build()
                    )
                }
                primaryItems.add(buildMainTrackEditedItem(clip, mainTrack!!, canvasW, canvasH, project.fps))
                cursorMs = clip.endTimeMs
            }
            if (project.totalDurationMs > cursorMs + 100L) {
                primaryItems.add(
                    EditedMediaItem.Builder(
                        MediaItem.Builder()
                            .setUri(Uri.fromFile(tempBaseFile))
                            .setImageDurationMs((project.totalDurationMs - cursorMs).coerceAtLeast(100L))
                            .build()
                    ).setFrameRate(project.fps.coerceIn(15, 60)).build()
                )
            }
        }

        val sequences = mutableListOf<EditedMediaItemSequence>()
        @Suppress("DEPRECATION")
        val mainSeq = EditedMediaItemSequence.Builder(primaryItems)
            .experimentalSetForceAudioTrack(true)
            .build()
        sequences.add(mainSeq)

        // Add parallel audio tracks (ORIGINAL_AUDIO, MUSIC, VOICEOVER)
        val audioTrackKinds = listOf(
            TimelineTrackKind.ORIGINAL_AUDIO,
            TimelineTrackKind.MUSIC,
            TimelineTrackKind.VOICEOVER
        )
        for (kind in audioTrackKinds) {
            val track = project.tracks.firstOrNull { it.kind == kind } ?: continue
            if (track.isMuted || track.clips.isEmpty()) continue
            buildAudioSequenceOrNull(track)?.let { sequences.add(it) }
        }

        // Global Compositor Overlay + Color Master GlEffect
        val globalEffects = mutableListOf<Effect>()
        val hasOverlayLayers = project.tracks.any { t ->
            t.isVisible && t.kind != TimelineTrackKind.MAIN_VIDEO && t.kind.isVisualCapable && t.clips.isNotEmpty()
        }
        if (hasOverlayLayers) {
            globalEffects.add(OverlayEffect(listOf(overlay)))
        }

        val applyToneMap = project.colorMaster.hdrMode == HdrProcessingMode.TONE_MAP_TO_SDR ||
            (project.colorMaster.hdrMode == HdrProcessingMode.AUTO_DETECT && mainClips.any { it.isHdr })
        val colorEffect = ColorMasterGlEffect(project.colorMaster, applyToneMap)
        if (!colorEffect.isNoOp(canvasW, canvasH)) {
            globalEffects.add(colorEffect)
        }

        val hdrMode = when (project.colorMaster.hdrMode) {
            HdrProcessingMode.PRESERVE_HDR -> Composition.HDR_MODE_KEEP_HDR
            HdrProcessingMode.TONE_MAP_TO_SDR, HdrProcessingMode.AUTO_DETECT ->
                Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
        }

        return Composition.Builder(sequences)
            .setHdrMode(hdrMode)
            .setEffects(Effects(emptyList(), globalEffects))
            .build()
    }

    private fun buildMainTrackEditedItem(
        clip: MultiTrackClip,
        track: TimelineTrack,
        canvasW: Int,
        canvasH: Int,
        fps: Int
    ): EditedMediaItem {
        val uri = Uri.parse(clip.mediaUri ?: "")
        val mediaBuilder = MediaItem.Builder().setUri(uri)
        if (clip.isImage) {
            mediaBuilder.setImageDurationMs(clip.durationMs.coerceIn(300L, 60_000L))
        } else {
            val start = clip.trimStartMs.coerceAtLeast(0L)
            val end = clip.trimEndMs.coerceAtLeast(start + 250L)
            if (start > 0L || end < clip.sourceDurationMs) {
                mediaBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(start)
                        .setEndPositionMs(end)
                        .build()
                )
            }
        }

        val videoEffects = mutableListOf<Effect>()
        videoEffects.add(Presentation.createForWidthAndHeight(canvasW, canvasH, Presentation.LAYOUT_SCALE_TO_FIT))

        val clipDurUs = clip.durationMs.coerceAtLeast(300L) * 1000L
        val transUs = (clip.transitionDurationMs.coerceIn(200L, 2500L) * 1000L).coerceAtMost(clipDurUs / 2L)
        if (clip.transitionIn != VideoTransitionType.NONE || clip.transitionOut != VideoTransitionType.NONE) {
            videoEffects.add(
                TransitionMatrixEffect(
                    clipDurationUs = clipDurUs,
                    inType = clip.transitionIn,
                    inDurationUs = if (clip.transitionIn != VideoTransitionType.NONE) transUs else 0L,
                    outType = clip.transitionOut,
                    outDurationUs = if (clip.transitionOut != VideoTransitionType.NONE) transUs else 0L
                )
            )
            val shader = TransitionShaderEffect(
                clipDurationUs = clipDurUs,
                inType = clip.transitionIn,
                inDurationUs = if (clip.transitionIn != VideoTransitionType.NONE) transUs else 0L,
                outType = clip.transitionOut,
                outDurationUs = if (clip.transitionOut != VideoTransitionType.NONE) transUs else 0L
            )
            if (!shader.isNoOp(canvasW, canvasH)) {
                videoEffects.add(shader)
            }
        }

        val audioProcessors = mutableListOf<AudioProcessor>()
        val removeAudio = clip.isImage || !clip.hasAudio || track.isMuted
        if (!removeAudio) {
            val gain = (clip.volume * track.volume).coerceIn(0f, 2f)
            if (abs(gain - 1f) > 0.02f) {
                audioProcessors.add(VolumeGainAudioProcessor(gain))
            }
            audioProcessors.add(stereoNormalizationProcessor())
        }

        val builder = EditedMediaItem.Builder(mediaBuilder.build())
            .setEffects(Effects(audioProcessors, videoEffects))
            .setRemoveAudio(removeAudio)
        if (clip.isImage) builder.setFrameRate(fps.coerceIn(15, 60))
        return builder.build()
    }

    private fun buildAudioSequenceOrNull(track: TimelineTrack): EditedMediaItemSequence? {
        val sorted = track.clips.filter { !it.mediaUri.isNullOrBlank() }.sortedBy { it.startTimeMs }
        if (sorted.isEmpty()) return null
        @Suppress("DEPRECATION")
        val seqBuilder = EditedMediaItemSequence.Builder(emptyList())
        var cursorMs = 0L
        for (clip in sorted) {
            if (clip.startTimeMs > cursorMs + 40L) {
                seqBuilder.addGap((clip.startTimeMs - cursorMs) * 1000L)
                cursorMs = clip.startTimeMs
            }
            val start = clip.trimStartMs.coerceAtLeast(0L)
            val end = (start + clip.durationMs).coerceAtLeast(start + 250L)
            val media = MediaItem.Builder()
                .setUri(Uri.parse(clip.mediaUri))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(start)
                        .setEndPositionMs(end)
                        .build()
                ).build()
            val processors = mutableListOf<AudioProcessor>()
            val gain = (clip.volume * track.volume).coerceIn(0f, 2f)
            if (abs(gain - 1f) > 0.02f) {
                processors.add(VolumeGainAudioProcessor(gain))
            }
            processors.add(stereoNormalizationProcessor())
            seqBuilder.addItem(
                EditedMediaItem.Builder(media)
                    .setRemoveVideo(true)
                    .setEffects(Effects(processors, emptyList()))
                    .build()
            )
            cursorMs += clip.durationMs
        }
        return seqBuilder.build()
    }

    private fun stereoNormalizationProcessor(): ChannelMixingAudioProcessor {
        val processor = ChannelMixingAudioProcessor()
        processor.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(1, 2))
        processor.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(2, 2))
        return processor
    }
}

@OptIn(UnstableApi::class)
private class MultiTrackCompositeOverlay(
    private val context: Context,
    private val project: MultiTrackProjectState,
    private val canvasWidth: Int,
    private val canvasHeight: Int
) : BitmapOverlay() {

    private var currentBitmap: Bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
    private var lastBucketMs = Long.MIN_VALUE
    private val imageCache = mutableMapOf<String, Bitmap>()
    private val videoRetrievers = mutableMapOf<String, MediaMetadataRetriever>()

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val timeMs = (presentationTimeUs / 1000L).coerceAtLeast(0L)
        val bucket = timeMs / 33L
        if (bucket == lastBucketMs) return currentBitmap
        lastBucketMs = bucket

        val rendered = MultiTrackFrameCompositor.renderFrameAt(
            project = project,
            playheadMs = timeMs,
            outWidth = canvasWidth,
            outHeight = canvasHeight,
            includeMainTrackMedia = false,
            applyColorMaster = false
        ) { clip, localMs ->
            loadLayerFrame(clip, localMs)
        }
        currentBitmap.recycle()
        currentBitmap = rendered
        return currentBitmap
    }

    private fun loadLayerFrame(clip: MultiTrackClip, localMs: Long): Bitmap? {
        val uriStr = clip.mediaUri ?: return null
        if (clip.isImage) {
            return imageCache.getOrPut(uriStr) {
                runCatching {
                    context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { stream ->
                        BitmapFactory.decodeStream(stream)
                    }
                }.getOrNull() ?: Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
            }
        }
        val retriever = videoRetrievers.getOrPut(uriStr) {
            MediaMetadataRetriever().apply {
                runCatching { setDataSource(context, Uri.parse(uriStr)) }
            }
        }
        val srcUs = (clip.trimStartMs + localMs).coerceAtLeast(0L) * 1000L
        return runCatching {
            retriever.getFrameAtTime(srcUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        }.getOrNull()
    }

    @Volatile
    private var released = false

    override fun release() {
        if (released) return
        released = true
        runCatching { super.release() }
        runCatching { if (!currentBitmap.isRecycled) currentBitmap.recycle() }
        imageCache.values.forEach { runCatching { if (!it.isRecycled) it.recycle() } }
        imageCache.clear()
        videoRetrievers.values.forEach { runCatching { it.release() } }
        videoRetrievers.clear()
    }
}
