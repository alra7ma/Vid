package com.vidiohatak.videoeditor

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.AdCreatorConfig
import com.vidiohatak.domain.AdTemplateStyle
import com.vidiohatak.domain.AiDirectorPlan
import com.vidiohatak.domain.AutoMontageReport
import com.vidiohatak.domain.AutomaticCreatorConfig
import com.vidiohatak.domain.BeatSyncAnalysis
import com.vidiohatak.domain.CandidateThumbnailFrame
import com.vidiohatak.domain.ChartBarItem
import com.vidiohatak.domain.ClipCompositingConfig
import com.vidiohatak.domain.ClipKeyframe
import com.vidiohatak.domain.ColorMasterConfig
import com.vidiohatak.domain.CompositingMaskShape
import com.vidiohatak.domain.CompositingShapeKind
import com.vidiohatak.domain.CreatorAudioAsset
import com.vidiohatak.domain.CreatorMediaAsset
import com.vidiohatak.domain.DocumentaryConfig
import com.vidiohatak.domain.EasingCurveType
import com.vidiohatak.domain.GeneratedSceneDraft
import com.vidiohatak.domain.KeyframeProperty
import com.vidiohatak.domain.MotionEnterExitStyle
import com.vidiohatak.domain.MotionGraphicCategory
import com.vidiohatak.domain.MotionGraphicConfig
import com.vidiohatak.domain.MultiTrackClip
import com.vidiohatak.domain.MultiTrackProjectState
import com.vidiohatak.domain.PhotoAspectMode
import com.vidiohatak.domain.PresentationConfig
import com.vidiohatak.domain.PresentationSlide
import com.vidiohatak.domain.ThumbnailStudioConfig
import com.vidiohatak.domain.ThumbnailTemplateStyle
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object AiCreatorProjectBuilder {

    fun buildAutomaticProject(
        config: AutomaticCreatorConfig,
        beatSync: BeatSyncAnalysis? = null
    ): MultiTrackProjectState {
        var state = MultiTrackTimelinePlanner.createDefaultProject(
            config.titleHeadline.ifBlank { "مشروع ${config.style.labelAr}" }
        ).copy(
            colorMaster = ColorMasterConfig(
                exposureEv = config.style.exposureEv,
                saturation = config.style.saturation,
                temperature = config.style.temperature
            )
        )

        val items = config.mediaItems
        if (items.isEmpty()) return state

        val totalTargetMs = (config.targetTotalDurationSec.coerceIn(5, 600) * 1000L)
        val slots: List<Pair<Long, Long>> = if (beatSync != null && beatSync.beatTimestampsMs.size >= 2) {
            BeatSyncPlanner.computeBeatSyncedSlots(items.size, beatSync, config.style.recommendedClipMs)
        } else {
            val equalDur = (totalTargetMs / items.size).coerceIn(1200L, 20_000L)
            var cursor = 0L
            items.map { item ->
                val dur = if (item.assignedDurationMs > 300L && config.targetTotalDurationSec == 30) {
                    item.assignedDurationMs
                } else equalDur
                val pair = cursor to dur
                cursor += dur
                pair
            }
        }

        items.forEachIndexed { idx, asset ->
            val (startMs, rawDur) = slots[idx]
            val dur = if (asset.isImage) rawDur else min(rawDur, asset.sourceDurationMs.coerceAtLeast(1200L))
            val clip = MultiTrackClip(
                id = UUID.randomUUID().toString(),
                trackId = "track_main_video",
                title = asset.title,
                mediaUri = asset.uri,
                isImage = asset.isImage,
                startTimeMs = startMs,
                durationMs = dur,
                sourceDurationMs = if (asset.isImage) dur else asset.sourceDurationMs.coerceAtLeast(dur),
                trimStartMs = 0L,
                trimEndMs = dur,
                transitionIn = config.transition,
                transitionOut = if (idx == items.lastIndex) VideoTransitionType.FADE_OUT else VideoTransitionType.NONE,
                transitionDurationMs = min(650L, dur / 3L),
                hasAudio = !asset.isImage,
                width = asset.width,
                height = asset.height,
                keyframes = if (asset.isImage) {
                    listOf(
                        ClipKeyframe(UUID.randomUUID().toString(), KeyframeProperty.ZOOM, 0L, 1.0f, EasingCurveType.EASE_IN_OUT),
                        ClipKeyframe(UUID.randomUUID().toString(), KeyframeProperty.ZOOM, dur, 1.14f, EasingCurveType.EASE_IN_OUT)
                    )
                } else emptyList()
            )
            state = MultiTrackTimelinePlanner.addClipToTrack(state, TimelineTrackKind.MAIN_VIDEO, clip)

            if (asset.customCaption.isNotBlank()) {
                state = MultiTrackTimelinePlanner.addClipToTrack(
                    state,
                    TimelineTrackKind.TEXTS,
                    MultiTrackClip(
                        id = UUID.randomUUID().toString(),
                        trackId = "track_texts",
                        title = asset.customCaption.take(16),
                        startTimeMs = startMs,
                        durationMs = dur,
                        textContent = asset.customCaption,
                        motionGraphic = MotionGraphicConfig(
                            category = MotionGraphicCategory.LOWER_THIRD,
                            enterStyle = config.style.enterStyle,
                            exitStyle = MotionEnterExitStyle.FADE
                        ),
                        compositing = ClipCompositingConfig(
                            posX = 0.5f,
                            posY = 0.82f,
                            shapeKind = CompositingShapeKind.PILL_BADGE
                        )
                    )
                )
            }
        }

        val totalMs = state.totalDurationMs
        if (config.titleHeadline.isNotBlank()) {
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.TEXTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_texts",
                    title = "المقدمة",
                    startTimeMs = 0L,
                    durationMs = min(3500L, totalMs),
                    textContent = config.titleHeadline,
                    motionGraphic = MotionGraphicConfig(
                        category = MotionGraphicCategory.INTROS,
                        enterStyle = config.style.enterStyle,
                        exitStyle = MotionEnterExitStyle.FADE
                    ),
                    compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.22f, fontSizeSp = 36f)
                )
            )
        }
        if (config.outroText.isNotBlank() && totalMs > 3000L) {
            val outDur = min(3000L, totalMs / 2L)
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.TEXTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_texts",
                    title = "الخاتمة",
                    startTimeMs = (totalMs - outDur).coerceAtLeast(0L),
                    durationMs = outDur,
                    textContent = config.outroText,
                    motionGraphic = MotionGraphicConfig(
                        category = MotionGraphicCategory.OUTROS,
                        enterStyle = MotionEnterExitStyle.FADE,
                        exitStyle = MotionEnterExitStyle.FADE
                    ),
                    compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.5f, shapeKind = CompositingShapeKind.PILL_BADGE)
                )
            )
        }

        state = attachAudioTracks(state, config.musicAsset, config.voiceoverAsset, totalMs)
        return state
    }

    fun buildFromDirectorPlan(
        plan: AiDirectorPlan,
        mediaItems: List<CreatorMediaAsset>,
        musicList: List<CreatorAudioAsset>,
        voiceover: CreatorAudioAsset? = null
    ): MultiTrackProjectState {
        val chosenAssets = plan.scenes.mapNotNull { decision ->
            mediaItems.getOrNull(decision.mediaIndex)?.copy(
                assignedDurationMs = decision.suggestedDurationMs,
                customCaption = decision.suggestedTitle
            )
        }
        val music = plan.recommendedMusicIndex?.let { musicList.getOrNull(it) }
        val autoCfg = AutomaticCreatorConfig(
            style = plan.style,
            mediaItems = if (chosenAssets.isNotEmpty()) chosenAssets else mediaItems,
            musicAsset = music,
            voiceoverAsset = voiceover,
            targetTotalDurationSec = plan.targetTotalDurationSec,
            transition = plan.scenes.firstOrNull()?.transition ?: plan.style.defaultTransition,
            titleHeadline = plan.introTitle,
            outroText = plan.outroTitle
        )
        return buildAutomaticProject(autoCfg, beatSync = null)
    }

    fun buildFromAutoMontage(
        report: AutoMontageReport,
        musicAsset: CreatorAudioAsset? = null
    ): MultiTrackProjectState {
        var state = MultiTrackTimelinePlanner.createDefaultProject("مونتاج تلقائي: ${report.style.labelAr}")
        var cursorMs = 0L
        for (seg in report.includedSegments) {
            val dur = seg.durationMs
            val clip = MultiTrackClip(
                id = UUID.randomUUID().toString(),
                trackId = "track_main_video",
                title = "${seg.sourceTitle} (${seg.tag.labelAr})",
                mediaUri = seg.sourceUri,
                isImage = seg.startMs == 0L && seg.shakeScore == 0f && seg.endMs == report.style.preferredClipMs,
                startTimeMs = cursorMs,
                durationMs = dur,
                sourceDurationMs = max(seg.endMs, dur),
                trimStartMs = seg.startMs,
                trimEndMs = seg.endMs,
                transitionIn = report.suggestedTransition,
                transitionDurationMs = min(500L, dur / 3L),
                hasAudio = true
            )
            state = MultiTrackTimelinePlanner.addClipToTrack(state, TimelineTrackKind.MAIN_VIDEO, clip)
            cursorMs += dur
        }
        return attachAudioTracks(state, musicAsset, null, state.totalDurationMs)
    }

    fun buildDocumentaryProject(config: DocumentaryConfig): MultiTrackProjectState {
        var state = MultiTrackTimelinePlanner.createDefaultProject(config.title.ifBlank { "وثائقي" })
            .copy(
                colorMaster = ColorMasterConfig(exposureEv = -0.04f, saturation = 0.94f, temperature = -0.05f)
            )
        var cursorMs = 0L
        config.chapters.forEachIndexed { idx, ch ->
            val dur = (ch.durationSec.coerceIn(2, 45) * 1000L)
            if (!ch.mediaUri.isNullOrBlank()) {
                state = MultiTrackTimelinePlanner.addClipToTrack(
                    state,
                    TimelineTrackKind.MAIN_VIDEO,
                    MultiTrackClip(
                        id = UUID.randomUUID().toString(),
                        trackId = "track_main_video",
                        title = ch.chapterTitle,
                        mediaUri = ch.mediaUri,
                        isImage = ch.isImage,
                        startTimeMs = cursorMs,
                        durationMs = dur,
                        sourceDurationMs = dur,
                        trimStartMs = 0L,
                        trimEndMs = dur,
                        transitionIn = VideoTransitionType.CROSSFADE,
                        hasAudio = !ch.isImage
                    )
                )
            }
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.TEXTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_texts",
                    title = "فصل ${idx + 1}",
                    startTimeMs = cursorMs,
                    durationMs = min(3500L, dur),
                    textContent = "${idx + 1}. ${ch.chapterTitle}",
                    motionGraphic = MotionGraphicConfig(
                        category = MotionGraphicCategory.LOWER_THIRD,
                        enterStyle = MotionEnterExitStyle.SLIDE_HORIZONTAL,
                        exitStyle = MotionEnterExitStyle.FADE
                    ),
                    compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.80f, shapeKind = CompositingShapeKind.PILL_BADGE)
                )
            )
            if (ch.narrationScript.isNotBlank()) {
                state = MultiTrackTimelinePlanner.addClipToTrack(
                    state,
                    TimelineTrackKind.SUBTITLES,
                    MultiTrackClip(
                        id = UUID.randomUUID().toString(),
                        trackId = "track_subtitles",
                        title = "تعليق فصل ${idx + 1}",
                        startTimeMs = cursorMs + 200L,
                        durationMs = (dur - 300L).coerceAtLeast(800L),
                        textContent = ch.narrationScript.take(140),
                        compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.90f, fontSizeSp = 24f)
                    )
                )
            }
            cursorMs += dur
        }
        val total = max(cursorMs, 4000L)
        if (config.introTitle.isNotBlank()) {
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.TEXTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_texts",
                    title = "مقدمة الوثائقي",
                    startTimeMs = 0L,
                    durationMs = min(3500L, total),
                    textContent = config.introTitle,
                    compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.22f, fontSizeSp = 36f)
                )
            )
        }
        if (config.outroTitle.isNotBlank() && total > 3500L) {
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.TEXTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_texts",
                    title = "خاتمة الوثائقي",
                    startTimeMs = total - 3000L,
                    durationMs = 3000L,
                    textContent = config.outroTitle,
                    compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.5f, shapeKind = CompositingShapeKind.PILL_BADGE)
                )
            )
        }
        return attachAudioTracks(state, config.musicAsset, config.voiceoverAsset, total)
    }

    fun buildAdProject(config: AdCreatorConfig): MultiTrackProjectState {
        var state = MultiTrackTimelinePlanner.createDefaultProject(
            config.productName.ifBlank { config.template.labelAr }
        ).copy(
            colorMaster = ColorMasterConfig(exposureEv = 0.08f, saturation = 1.2f, vibrance = 0.25f)
        )

        val clipDur = config.template.clipDurationMs
        var cursorMs = 0L
        config.mediaItems.forEachIndexed { idx, item ->
            val dur = if (item.isImage) clipDur else min(clipDur + 1200L, item.sourceDurationMs.coerceAtLeast(1500L))
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.MAIN_VIDEO,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_main_video",
                    title = item.title,
                    mediaUri = item.uri,
                    isImage = item.isImage,
                    startTimeMs = cursorMs,
                    durationMs = dur,
                    sourceDurationMs = if (item.isImage) dur else item.sourceDurationMs.coerceAtLeast(dur),
                    trimStartMs = 0L,
                    trimEndMs = dur,
                    transitionIn = if (idx == 0) VideoTransitionType.ZOOM else VideoTransitionType.PUSH,
                    hasAudio = !item.isImage
                )
            )
            cursorMs += dur
        }
        val total = max(cursorMs, 4000L)

        // Product Headline + Brand Color Banner
        val headline = buildString {
            append(config.productName.ifBlank { config.template.labelAr })
            if (config.optionalPrice.isNotBlank()) append(" — ${config.optionalPrice}")
        }
        state = MultiTrackTimelinePlanner.addClipToTrack(
            state,
            TimelineTrackKind.TEXTS,
            MultiTrackClip(
                id = UUID.randomUUID().toString(),
                trackId = "track_texts",
                title = "عنوان الإعلان",
                startTimeMs = 0L,
                durationMs = total,
                textContent = headline,
                motionGraphic = MotionGraphicConfig(
                    category = MotionGraphicCategory.LOWER_THIRD,
                    enterStyle = config.template.motionStyle,
                    exitStyle = MotionEnterExitStyle.FADE
                ),
                compositing = ClipCompositingConfig(
                    posX = 0.5f,
                    posY = 0.16f,
                    shapeKind = CompositingShapeKind.PILL_BADGE,
                    shapeColorArgb = config.primaryColorArgb,
                    backgroundColorArgb = config.primaryColorArgb,
                    fontSizeSp = 32f
                )
            )
        )

        if (config.productDescription.isNotBlank()) {
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.SUBTITLES,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_subtitles",
                    title = "وصف المنتج",
                    startTimeMs = 300L,
                    durationMs = (total - 300L).coerceAtLeast(800L),
                    textContent = config.productDescription.take(120),
                    compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.78f, fontSizeSp = 24f)
                )
            )
        }

        if (config.contactInfo.isNotBlank()) {
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.TEXTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_texts",
                    title = "تواصل معنا",
                    startTimeMs = 0L,
                    durationMs = total,
                    textContent = Formatters.wrapLtr(config.contactInfo),
                    compositing = ClipCompositingConfig(
                        posX = 0.5f,
                        posY = 0.90f,
                        shapeKind = CompositingShapeKind.RECTANGLE,
                        shapeColorArgb = config.accentColorArgb,
                        backgroundColorArgb = 0xDD0B1324L,
                        fontSizeSp = 22f
                    )
                )
            )
        }

        if (!config.logoUri.isNullOrBlank()) {
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.LOGOS_AND_EFFECTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_logos_and_effects",
                    title = "شعار العلامة",
                    mediaUri = config.logoUri,
                    isImage = true,
                    startTimeMs = 0L,
                    durationMs = total,
                    sourceDurationMs = total,
                    compositing = ClipCompositingConfig(
                        posX = 0.14f,
                        posY = 0.15f,
                        scale = 0.22f,
                        maskShape = CompositingMaskShape.ROUNDED_CARD
                    )
                )
            )
        }

        return attachAudioTracks(state, config.musicAsset, null, total)
    }

    fun buildPresentationProject(
        context: Context,
        config: PresentationConfig
    ): MultiTrackProjectState {
        var state = MultiTrackTimelinePlanner.createDefaultProject(config.presentationTitle.ifBlank { "عرض مرئي" })
        val slideDir = File(context.cacheDir, "presentation_slides").apply { mkdirs() }
        var cursorMs = 0L

        config.slides.forEachIndexed { idx, slide ->
            val dur = (slide.durationSec.coerceIn(2, 45) * 1000L)
            val slideBitmap = renderPresentationSlideBitmap(context, slide, config.accentColorArgb, 1280, 720)
            val slideFile = File(slideDir, "slide_${idx}_${System.currentTimeMillis()}.png")
            FileOutputStream(slideFile).use { fos -> slideBitmap.compress(Bitmap.CompressFormat.PNG, 95, fos) }
            slideBitmap.recycle()

            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.MAIN_VIDEO,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_main_video",
                    title = slide.title.ifBlank { "شريحة ${idx + 1}" },
                    mediaUri = Uri.fromFile(slideFile).toString(),
                    isImage = true,
                    startTimeMs = cursorMs,
                    durationMs = dur,
                    sourceDurationMs = dur,
                    trimStartMs = 0L,
                    trimEndMs = dur,
                    transitionIn = slide.transition
                )
            )

            if (!slide.slideVoiceoverUri.isNullOrBlank()) {
                state = MultiTrackTimelinePlanner.addClipToTrack(
                    state,
                    TimelineTrackKind.VOICEOVER,
                    MultiTrackClip(
                        id = UUID.randomUUID().toString(),
                        trackId = "track_voiceover",
                        title = "تعليق شريحة ${idx + 1}",
                        mediaUri = slide.slideVoiceoverUri,
                        startTimeMs = cursorMs,
                        durationMs = dur,
                        sourceDurationMs = dur,
                        hasAudio = true
                    )
                )
            }
            cursorMs += dur
        }
        return attachAudioTracks(state, config.backgroundMusic, null, max(cursorMs, 4000L))
    }

    fun buildMultiSceneProject(
        title: String,
        scenes: List<GeneratedSceneDraft>,
        sceneMediaUris: Map<String, String>
    ): MultiTrackProjectState {
        var state = MultiTrackTimelinePlanner.createDefaultProject(title.ifBlank { "مشاهد مولدة" })
        var cursorMs = 0L
        for (scene in scenes) {
            val dur = (scene.durationSec.coerceIn(2, 20) * 1000L)
            val uri = sceneMediaUris[scene.id] ?: scene.attachedMediaUri
            if (!uri.isNullOrBlank()) {
                state = MultiTrackTimelinePlanner.addClipToTrack(
                    state,
                    TimelineTrackKind.MAIN_VIDEO,
                    MultiTrackClip(
                        id = UUID.randomUUID().toString(),
                        trackId = "track_main_video",
                        title = scene.title,
                        mediaUri = uri,
                        isImage = true,
                        startTimeMs = cursorMs,
                        durationMs = dur,
                        sourceDurationMs = dur,
                        transitionIn = VideoTransitionType.CROSSFADE
                    )
                )
            }
            state = MultiTrackTimelinePlanner.addClipToTrack(
                state,
                TimelineTrackKind.TEXTS,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_texts",
                    title = scene.title,
                    startTimeMs = cursorMs,
                    durationMs = dur,
                    textContent = scene.title,
                    compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.22f, shapeKind = CompositingShapeKind.PILL_BADGE)
                )
            )
            if (scene.narration.isNotBlank()) {
                state = MultiTrackTimelinePlanner.addClipToTrack(
                    state,
                    TimelineTrackKind.SUBTITLES,
                    MultiTrackClip(
                        id = UUID.randomUUID().toString(),
                        trackId = "track_subtitles",
                        title = "سرد مشهد ${scene.sceneNumber}",
                        startTimeMs = cursorMs,
                        durationMs = dur,
                        textContent = scene.narration.take(140),
                        compositing = ClipCompositingConfig(posX = 0.5f, posY = 0.85f, fontSizeSp = 24f)
                    )
                )
            }
            cursorMs += dur
        }
        return state
    }

    fun renderPresentationSlideBitmap(
        context: Context,
        slide: PresentationSlide,
        accentColorArgb: Long,
        width: Int = 1280,
        height: Int = 720
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val accent = accentColorArgb.toInt()
        val bgPaint = Paint().apply {
            shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                Color.rgb(12, 18, 34),
                Color.rgb(22, 32, 56),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // Accent top bar
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
        canvas.drawRect(0f, 0f, width.toFloat(), 12f, barPaint)

        // Slide Title (Arabic RTL)
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 46f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val titleLayout = StaticLayout.Builder
            .obtain(slide.title.ifBlank { "شريحة العرض" }, 0, slide.title.ifBlank { "شريحة العرض" }.length, titlePaint, width - 120)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setTextDirection(TextDirectionHeuristics.ANYRTL_LTR)
            .build()
        canvas.save()
        canvas.translate(60f, 44f)
        titleLayout.draw(canvas)
        canvas.restore()

        val hasRightPanel = slide.chartItems.isNotEmpty() || !slide.mediaUri.isNullOrBlank()
        val bulletAreaW = if (hasRightPanel) (width * 0.46f).roundToInt() else (width - 120)
        val bulletPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            textSize = 28f
        }
        val bulletsText = slide.bulletPoints.filter { it.isNotBlank() }.joinToString("\n• ", prefix = if (slide.bulletPoints.any { it.isNotBlank() }) "• " else "")
        if (bulletsText.isNotBlank()) {
            val bLayout = StaticLayout.Builder
                .obtain(bulletsText, 0, bulletsText.length, bulletPaint, bulletAreaW)
                .setLineSpacing(10f, 1.15f)
                .setTextDirection(TextDirectionHeuristics.ANYRTL_LTR)
                .build()
            canvas.save()
            canvas.translate(if (hasRightPanel) width - bulletAreaW - 56f else 60f, 150f)
            bLayout.draw(canvas)
            canvas.restore()
        }

        // Optional bar chart from user's numeric values
        if (slide.chartItems.isNotEmpty()) {
            drawUserBarChart(canvas, slide.chartItems, accent, RectF(56f, 155f, width * 0.46f, height - 64f))
        } else if (!slide.mediaUri.isNullOrBlank()) {
            val slideImg = runCatching {
                context.contentResolver.openInputStream(Uri.parse(slide.mediaUri))?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            if (slideImg != null) {
                val dest = RectF(56f, 155f, width * 0.46f, height - 64f)
                canvas.drawBitmap(slideImg, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
                slideImg.recycle()
            }
        }
        return bmp
    }

    private fun drawUserBarChart(canvas: Canvas, items: List<ChartBarItem>, accentColor: Int, area: RectF) {
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 15, 23, 42) }
        canvas.drawRoundRect(area, 20f, 20f, cardPaint)
        val maxVal = items.maxOfOrNull { max(0f, it.value) }?.coerceAtLeast(1f) ?: 1f
        val barWidth = ((area.width() - 48f) / items.size.coerceAtLeast(1)) * 0.62f
        val step = (area.width() - 48f) / items.size.coerceAtLeast(1)
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentColor }
        val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 20f
            textAlign = Paint.Align.CENTER
        }

        items.forEachIndexed { idx, item ->
            val ratio = (item.value.coerceAtLeast(0f) / maxVal).coerceIn(0.04f, 1f)
            val usableH = area.height() - 96f
            val left = area.left + 28f + idx * step + (step - barWidth) * 0.5f
            val bottom = area.bottom - 48f
            val top = bottom - usableH * ratio
            canvas.drawRoundRect(RectF(left, top, left + barWidth, bottom), 10f, 10f, barPaint)
            canvas.drawText(item.label.take(10), left + barWidth * 0.5f, area.bottom - 18f, labelPaint)
            canvas.drawText(item.value.roundToInt().toString(), left + barWidth * 0.5f, top - 10f, labelPaint)
        }
    }

    suspend fun rankCandidateThumbnailFrames(
        context: Context,
        videoUri: Uri,
        sampleCount: Int = 8
    ): List<CandidateThumbnailFrame> = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val out = mutableListOf<CandidateThumbnailFrame>()
        try {
            retriever.setDataSource(context, videoUri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(1000L) ?: 8000L
            val count = sampleCount.coerceIn(3, 12)
            for (i in 0 until count) {
                val ts = ((i + 0.5f) / count * durationMs).toLong().coerceIn(0L, durationMs)
                val raw = retriever.getFrameAtTime(ts * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: continue
                val small = Bitmap.createScaledBitmap(raw, 128, 72, true)
                val luma = MotionAndStabilizationMath.extractLumaArray(small)
                val sharp = AutoMontageMath.computeSharpnessScore(luma, small.width, small.height)
                val bright = AutoMontageMath.computeBrightnessScore(luma)
                val score = (sharp * 0.65f + bright * 0.35f).coerceIn(0f, 1f)
                out.add(CandidateThumbnailFrame(ts, sharp, bright, score))
                if (small !== raw) small.recycle()
                raw.recycle()
            }
            out.sortedByDescending { it.overallScore }
        } catch (_: Throwable) {
            emptyList()
        } finally {
            runCatching { retriever.release() }
        }
    }

    fun renderThumbnailStudioBitmap(
        backdrop: Bitmap?,
        logo: Bitmap?,
        config: ThumbnailStudioConfig
    ): Bitmap {
        val (w, h) = when (config.aspectMode) {
            PhotoAspectMode.REEL_9_16 -> 1080 to 1920
            PhotoAspectMode.SQUARE_1_1 -> 1080 to 1080
            PhotoAspectMode.PORTRAIT_4_5 -> 1080 to 1350
            else -> 1280 to 720
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        if (backdrop != null) {
            canvas.drawBitmap(backdrop, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            val scrim = Paint().apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    Color.argb(60, 0, 0, 0),
                    Color.argb(225, 8, 12, 22),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), scrim)
        } else {
            bgPaint.color = config.backgroundTintArgb.toInt()
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
        }

        val accent = config.accentColorArgb.toInt()
        when (config.template) {
            ThumbnailTemplateStyle.YOUTUBE_BOLD -> {
                val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 14f
                    color = accent
                }
                canvas.drawRoundRect(RectF(18f, 18f, w - 18f, h - 18f), 26f, 26f, border)
            }
            ThumbnailTemplateStyle.PODCAST_SPLIT -> {
                val strip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
                canvas.drawRect(0f, h * 0.64f, w.toFloat(), h * 0.66f, strip)
            }
            ThumbnailTemplateStyle.PRODUCT_PROMO -> {
                val cornerTag = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
                canvas.drawRoundRect(RectF(w * 0.06f, h * 0.08f, w * 0.36f, h * 0.19f), 20f, 20f, cornerTag)
            }
            ThumbnailTemplateStyle.TUTORIAL_STEP, ThumbnailTemplateStyle.CINEMATIC_MINIMAL -> {
                val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
                canvas.drawRect(w * 0.1f, h * 0.88f, w * 0.9f, h * 0.89f, line)
            }
        }

        if (config.badgeText.isNotBlank()) {
            val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
            val bTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                textSize = (min(w, h) * 0.045f * config.fontSizeScale).coerceIn(24f, 64f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val bw = bTextPaint.measureText(config.badgeText) + 56f
            val bh = bTextPaint.textSize + 28f
            val rect = RectF(w - bw - 48f, 44f, w - 48f, 44f + bh)
            canvas.drawRoundRect(rect, bh / 2f, bh / 2f, pillPaint)
            canvas.drawText(config.badgeText, rect.left + 28f, rect.top + bTextPaint.textSize + 8f, bTextPaint)
        }

        if (config.headline.isNotBlank()) {
            val hPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = config.textColorArgb.toInt()
                textSize = (min(w, h) * 0.085f * config.fontSizeScale).coerceIn(36f, 118f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setShadowLayer(12f, 2f, 4f, Color.BLACK)
            }
            val layout = StaticLayout.Builder
                .obtain(config.headline, 0, config.headline.length, hPaint, (w * 0.86f).roundToInt())
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setTextDirection(TextDirectionHeuristics.ANYRTL_LTR)
                .build()
            canvas.save()
            canvas.translate(w * 0.07f, (h - layout.height - h * 0.11f).coerceAtLeast(h * 0.25f))
            layout.draw(canvas)
            canvas.restore()
        }

        if (logo != null) {
            val size = (min(w, h) * 0.15f).coerceIn(72f, 200f)
            canvas.drawBitmap(logo, null, RectF(44f, 44f, 44f + size, 44f + size), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        return out
    }

    suspend fun saveThumbnailToDisk(
        storageManager: StorageWorkspaceManager,
        bitmap: Bitmap,
        prefix: String = "thumb_studio"
    ): AppResult<File> = withContext(Dispatchers.IO) {
        return@withContext try {
            val out = storageManager.createExportFile(prefix, "png")
            FileOutputStream(out).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
            AppResult.Success(out)
        } catch (t: Throwable) {
            AppResult.Error("فشل حفظ الغلاف: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    private fun attachAudioTracks(
        state: MultiTrackProjectState,
        musicAsset: CreatorAudioAsset?,
        voiceoverAsset: CreatorAudioAsset?,
        totalMs: Long
    ): MultiTrackProjectState {
        var next = state
        if (musicAsset != null) {
            val dur = if (musicAsset.durationMs > 500L) min(musicAsset.durationMs, totalMs) else totalMs
            next = MultiTrackTimelinePlanner.addClipToTrack(
                next,
                TimelineTrackKind.MUSIC,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_music",
                    title = musicAsset.title,
                    mediaUri = musicAsset.uri,
                    startTimeMs = 0L,
                    durationMs = dur,
                    sourceDurationMs = musicAsset.durationMs.coerceAtLeast(dur),
                    trimStartMs = 0L,
                    trimEndMs = dur,
                    volume = if (voiceoverAsset != null) 0.45f else 0.75f,
                    hasAudio = true
                )
            )
        }
        if (voiceoverAsset != null) {
            val dur = if (voiceoverAsset.durationMs > 500L) min(voiceoverAsset.durationMs, totalMs) else totalMs
            next = MultiTrackTimelinePlanner.addClipToTrack(
                next,
                TimelineTrackKind.VOICEOVER,
                MultiTrackClip(
                    id = UUID.randomUUID().toString(),
                    trackId = "track_voiceover",
                    title = voiceoverAsset.title,
                    mediaUri = voiceoverAsset.uri,
                    startTimeMs = 0L,
                    durationMs = dur,
                    sourceDurationMs = voiceoverAsset.durationMs.coerceAtLeast(dur),
                    trimStartMs = 0L,
                    trimEndMs = dur,
                    volume = 1.0f,
                    hasAudio = true
                )
            )
        }
        return next
    }
}
