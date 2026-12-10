package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.vidiohatak.ai.AiVideoDirectorService
import com.vidiohatak.core.AppResult
import com.vidiohatak.data.RoomProjectRepository
import com.vidiohatak.data.VidiohatakDatabase
import com.vidiohatak.domain.AdCreatorConfig
import com.vidiohatak.domain.AdTemplateStyle
import com.vidiohatak.domain.AiCreatorSubStudio
import com.vidiohatak.domain.AnalyzedMontageSegment
import com.vidiohatak.domain.AutoMontageReport
import com.vidiohatak.domain.AutoMontageStyle
import com.vidiohatak.domain.AutoVideoStyle
import com.vidiohatak.domain.AutomaticCreatorConfig
import com.vidiohatak.domain.BeatSyncAnalysis
import com.vidiohatak.domain.BeatSyncMode
import com.vidiohatak.domain.ChartBarItem
import com.vidiohatak.domain.CreatorAudioAsset
import com.vidiohatak.domain.CreatorMediaAsset
import com.vidiohatak.domain.DocumentaryChapter
import com.vidiohatak.domain.DocumentaryConfig
import com.vidiohatak.domain.MontageSegmentTag
import com.vidiohatak.domain.PhotoAspectMode
import com.vidiohatak.domain.PresentationConfig
import com.vidiohatak.domain.PresentationSlide
import com.vidiohatak.domain.ShortClipCandidate
import com.vidiohatak.domain.ThumbnailStudioConfig
import com.vidiohatak.domain.ThumbnailTemplateStyle
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.VideoTransitionType
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.platform.StorageStatsHelper
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.ui.viewmodel.AiVideoCreatorViewModel
import com.vidiohatak.ui.viewmodel.MultiTrackStudioViewModel
import com.vidiohatak.videoeditor.AiCreatorProjectBuilder
import com.vidiohatak.videoeditor.AutoMontageMath
import com.vidiohatak.videoeditor.BeatSyncPlanner
import com.vidiohatak.videoeditor.MultiTrackVideoExporter
import com.vidiohatak.videoeditor.ShortVideoReframeAndBatchExporter
import com.vidiohatak.videoeditor.VoiceoverRecorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiVideoCreatorTest {

    private fun solidBitmap(w: Int, h: Int, color: Int): Bitmap {
        val px = IntArray(w * h) { color }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun checkerboardBitmap(w: Int, h: Int): Bitmap {
        val px = IntArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if (((x / 4) + (y / 4)) % 2 == 0) Color.WHITE else Color.BLACK
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    @Test
    fun autoMontageMath_computesSharpnessHistogramSaliencyAndTags() {
        val w = 32
        val h = 24
        val flatLuma = FloatArray(w * h) { 0.5f }
        val highContrastLuma = FloatArray(w * h) { idx ->
            val x = idx % w
            val y = idx / w
            if ((x + y) % 2 == 0) 1f else 0f
        }
        assertEquals(0f, AutoMontageMath.computeSharpnessScore(flatLuma, w, h), 0.001f)
        assertTrue(AutoMontageMath.computeSharpnessScore(highContrastLuma, w, h) > 0.8f)

        val redA = solidBitmap(32, 32, Color.rgb(220, 40, 40))
        val redB = solidBitmap(32, 32, Color.rgb(218, 42, 42))
        val blue = solidBitmap(32, 32, Color.rgb(20, 210, 230))
        val histA = AutoMontageMath.computeColorHistogram24(redA)
        val histB = AutoMontageMath.computeColorHistogram24(redB)
        val histBlue = AutoMontageMath.computeColorHistogram24(blue)
        assertTrue(AutoMontageMath.histogramSimilarity(histA, histB) > 0.95f)
        assertTrue(AutoMontageMath.histogramSimilarity(histA, histBlue) < 0.25f)

        // Saliency centroid pulls toward high-contrast region in bottom-right
        val salBmp = Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        for (y in 20 until 29) {
            for (x in 28 until 39) {
                salBmp.setPixel(x, y, if ((x + y) % 2 == 0) Color.rgb(220, 160, 120) else Color.BLACK)
            }
        }
        val (sx, sy) = AutoMontageMath.computeSaliencyCenter(salBmp)
        assertTrue("Expected focusX > 0.55, was $sx", sx > 0.55f)
        assertTrue("Expected focusY > 0.55, was $sy", sy > 0.55f)

        // Classifications
        val (shakyTag, shakyInc) = AutoMontageMath.classifyWindow(
            AutoMontageStyle.AUTO_HIGHLIGHT_REEL,
            sharpness = 0.8f,
            shakeScore = 0.9f,
            audioEnergy = 0.5f,
            sceneChangeDelta = 0.4f,
            duplicateSimilarity = 0.2f,
            hasSilenceOverlap = false
        )
        assertEquals(MontageSegmentTag.SHAKY_SHOT, shakyTag)
        assertFalse(shakyInc)

        val (dupTag, dupInc) = AutoMontageMath.classifyWindow(
            AutoMontageStyle.AUTO_HIGHLIGHT_REEL,
            sharpness = 0.8f,
            shakeScore = 0.1f,
            audioEnergy = 0.3f,
            sceneChangeDelta = 0.05f,
            duplicateSimilarity = 0.95f,
            hasSilenceOverlap = false
        )
        assertEquals(MontageSegmentTag.DUPLICATE_SCENE, dupTag)
        assertFalse(dupInc)

        val (silTag, silInc) = AutoMontageMath.classifyWindow(
            AutoMontageStyle.AUTO_HIGHLIGHT_REEL,
            sharpness = 0.35f,
            shakeScore = 0.1f,
            audioEnergy = 0.02f,
            sceneChangeDelta = 0.2f,
            duplicateSimilarity = 0.3f,
            hasSilenceOverlap = true
        )
        assertEquals(MontageSegmentTag.SILENCE, silTag)
        assertFalse(silInc)

        val (hlTag, hlInc) = AutoMontageMath.classifyWindow(
            AutoMontageStyle.AUTO_HIGHLIGHT_REEL,
            sharpness = 0.7f,
            shakeScore = 0.1f,
            audioEnergy = 0.8f,
            sceneChangeDelta = 0.2f,
            duplicateSimilarity = 0.3f,
            hasSilenceOverlap = false
        )
        assertEquals(MontageSegmentTag.HIGHLIGHT, hlTag)
        assertTrue(hlInc)
    }

    @Test
    fun beatSyncPlanner_computesBeatAlignedSlotsAcrossModes() {
        val beats = listOf(500L, 1000L, 1500L, 2000L, 2500L, 3000L, 3500L, 4000L)
        val fastAnalysis = BeatSyncAnalysis(
            audioUri = "file:///music.m4a",
            audioTitle = "إيقاع",
            durationMs = 5000L,
            bpm = 120f,
            beatTimestampsMs = beats,
            syncMode = BeatSyncMode.FAST
        )
        val fastSlots = BeatSyncPlanner.computeBeatSyncedSlots(3, fastAnalysis)
        assertEquals(3, fastSlots.size)
        assertEquals(500L, fastSlots[0].first)
        assertEquals(600L, fastSlots[0].second)
        assertEquals(1000L, fastSlots[1].first)

        val calmAnalysis = fastAnalysis.copy(syncMode = BeatSyncMode.CALM)
        val calmSlots = BeatSyncPlanner.computeBeatSyncedSlots(2, calmAnalysis)
        assertEquals(500L, calmSlots[0].first)
        assertEquals(2000L, calmSlots[0].second)

        val manualAnalysis = fastAnalysis.copy(
            syncMode = BeatSyncMode.MANUAL,
            manualBeatsPerCut = 2,
            manualOffsetMs = 150L
        )
        val manualSlots = BeatSyncPlanner.computeBeatSyncedSlots(2, manualAnalysis)
        assertEquals(650L, manualSlots[0].first)
        assertEquals(1000L, manualSlots[0].second)
    }

    @Test
    fun directorServiceParsers_boundUserIndicesAndDocumentaryNotesGuardAgainstFabrication() = runBlocking {
        val media = listOf(
            CreatorMediaAsset("m1", "file:///a.jpg", "صورة العائلة", isImage = true),
            CreatorMediaAsset("m2", "file:///b.mp4", "رحلة البحر", isImage = false, sourceDurationMs = 9000L)
        )
        val music = listOf(CreatorAudioAsset("file:///bgm.m4a", "موسيقى هادئة", 60_000L))
        val json = """
            {
              "style": "MEMORIES",
              "targetDurationSec": 35,
              "recommendedMusicIndex": 0,
              "introTitle": "ذكرياتنا الجميلة",
              "outroTitle": "إلى اللقاء",
              "rationaleAr": "تم اختيار إيقاع دافئ للصور.",
              "scenes": [
                {"mediaIndex": 0, "suggestedTitle": "لحظة البداية", "durationMs": 4000, "transition": "CROSSFADE", "noteAr": "دخول ناعم"},
                {"mediaIndex": 99, "suggestedTitle": "تجاوز فهرس", "durationMs": 5000, "transition": "DISSOLVE"}
              ]
            }
        """.trimIndent()
        val plan = AiVideoDirectorService.parseDirectorPlanJson(json, "فيديو تذكاري", media, music)
        assertEquals(AutoVideoStyle.MEMORIES, plan.style)
        assertEquals(35, plan.targetTotalDurationSec)
        assertEquals(0, plan.recommendedMusicIndex)
        assertFalse(plan.approvedByUser)
        assertEquals(2, plan.scenes.size)
        assertEquals(1, plan.scenes[1].mediaIndex) // Clamped safely to media.lastIndex

        val scenesJson = """
            {
              "scenes": [
                {"sceneNumber": 1, "title": "المقدمة", "narration": "مرحباً بكم", "visualCue": "لقطة عامة", "durationSec": 4}
              ]
            }
        """.trimIndent()
        val drafts = AiVideoDirectorService.parseScenesJson(scenesJson)
        assertEquals(1, drafts.size)
        assertEquals("المقدمة", drafts.first().title)

        // Documentary planner refuses empty notes so historical facts are never fabricated
        val service = AiVideoDirectorService()
        val docGuard = service.generateDocumentaryChaptersFromNotes("قصير", 3)
        assertTrue(docGuard is AppResult.Error)
    }

    @Test
    fun projectBuilder_buildsAutomaticMontageShortDocAdPresentationAndThumbnail() {
        val context = RuntimeEnvironment.getApplication()
        val storageManager = StorageWorkspaceManager(context, StorageStatsHelper(context))
        val assets = listOf(
            CreatorMediaAsset("a1", "file:///p1.jpg", "صورة 1", isImage = true, customCaption = "افتتاح"),
            CreatorMediaAsset("a2", "file:///v1.mp4", "مقطع 2", isImage = false, sourceDurationMs = 8000L)
        )
        val music = CreatorAudioAsset("file:///music.m4a", "خلفية موسيقية", 30_000L)
        val vo = CreatorAudioAsset("file:///vo.m4a", "تعليق", 12_000L)

        // All 8 Automatic styles build cleanly
        AutoVideoStyle.entries.forEach { st ->
            val proj = AiCreatorProjectBuilder.buildAutomaticProject(
                AutomaticCreatorConfig(
                    style = st,
                    mediaItems = assets,
                    musicAsset = music,
                    voiceoverAsset = vo,
                    targetTotalDurationSec = 24,
                    transition = st.defaultTransition,
                    titleHeadline = "عنوان",
                    outroText = "خاتمة"
                )
            )
            assertEquals(2, proj.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips.size)
            assertEquals(1, proj.tracks.first { it.kind == TimelineTrackKind.MUSIC }.clips.size)
            assertEquals(1, proj.tracks.first { it.kind == TimelineTrackKind.VOICEOVER }.clips.size)
            assertTrue(proj.tracks.first { it.kind == TimelineTrackKind.TEXTS }.clips.isNotEmpty())
        }

        // Auto Montage restore toggle
        val report = AutoMontageReport(
            style = AutoMontageStyle.AUTO_HIGHLIGHT_REEL,
            segments = listOf(
                AnalyzedMontageSegment("s1", "file:///v1.mp4", "مشهد 1", 0L, 3000L, 0.8f, 0.1f, 0.7f, 0.4f, 0.1f, MontageSegmentTag.HIGHLIGHT, isIncluded = true),
                AnalyzedMontageSegment("s2", "file:///v1.mp4", "مشهد 2", 3000L, 6000L, 0.3f, 0.8f, 0.2f, 0.2f, 0.2f, MontageSegmentTag.SHAKY_SHOT, isIncluded = false)
            ),
            suggestedTransition = VideoTransitionType.ZOOM
        )
        val montageProj = AiCreatorProjectBuilder.buildFromAutoMontage(report, music)
        assertEquals(1, montageProj.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips.size)

        // Short 9:16 + ROI focus
        val shortProj = ShortVideoReframeAndBatchExporter.buildSingleShortProject(
            ShortClipCandidate(
                id = "sh1",
                sourceUri = "file:///v1.mp4",
                title = "لقطة قصيرة",
                startMs = 1000L,
                endMs = 6000L,
                headline = "عنوان ريلز",
                subtitleText = "ترجمة توضيحية",
                focusX = 0.72f,
                focusY = 0.35f
            ),
            music
        )
        assertEquals(1080, shortProj.canvasWidth)
        assertEquals(1920, shortProj.canvasHeight)
        assertEquals(1, shortProj.tracks.first { it.kind == TimelineTrackKind.SUBTITLES }.clips.size)

        // Ad Creator Studio (6 templates)
        AdTemplateStyle.entries.forEach { tpl ->
            val adProj = AiCreatorProjectBuilder.buildAdProject(
                AdCreatorConfig(
                    template = tpl,
                    productName = "سماعة برو",
                    productDescription = "صوت نقي وعزل ضوضاء",
                    optionalPrice = "199 SAR",
                    contactInfo = "+966500000000",
                    logoUri = "file:///logo.png",
                    mediaItems = assets,
                    musicAsset = music
                )
            )
            assertEquals(1, adProj.tracks.first { it.kind == TimelineTrackKind.LOGOS_AND_EFFECTS }.clips.size)
            assertTrue(adProj.tracks.first { it.kind == TimelineTrackKind.TEXTS }.clips.any { it.textContent.contains("سماعة برو") })
        }

        // Documentary Maker
        val docProj = AiCreatorProjectBuilder.buildDocumentaryProject(
            DocumentaryConfig(
                title = "تاريخ التقنية",
                chapters = listOf(
                    DocumentaryChapter("c1", "البداية", "نص موثق من المستخدم", "file:///p1.jpg", isImage = true, durationSec = 5)
                ),
                voiceoverAsset = vo,
                musicAsset = music
            )
        )
        assertEquals(1, docProj.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips.size)
        assertEquals(1, docProj.tracks.first { it.kind == TimelineTrackKind.SUBTITLES }.clips.size)

        // Presentation Studio (renders PNG slides with Bar Charts + speaker VO)
        val presProj = AiCreatorProjectBuilder.buildPresentationProject(
            context,
            PresentationConfig(
                presentationTitle = "التقرير السنوي",
                slides = listOf(
                    PresentationSlide(
                        id = "sl1",
                        title = "المبيعات",
                        bulletPoints = listOf("نمو الربع الأول", "توسع الأسواق"),
                        chartItems = listOf(ChartBarItem("Q1", 40f), ChartBarItem("Q2", 85f)),
                        durationSec = 4,
                        slideVoiceoverUri = "file:///slide1.m4a"
                    )
                ),
                backgroundMusic = music
            )
        )
        assertEquals(1, presProj.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }.clips.size)
        assertEquals(1, presProj.tracks.first { it.kind == TimelineTrackKind.VOICEOVER }.clips.size)

        // Thumbnail Studio render + PNG save
        val backdrop = checkerboardBitmap(320, 180)
        val logo = solidBitmap(64, 64, Color.YELLOW)
        ThumbnailTemplateStyle.entries.forEach { tpl ->
            val rendered = AiCreatorProjectBuilder.renderThumbnailStudioBitmap(
                backdrop = backdrop,
                logo = logo,
                config = ThumbnailStudioConfig(
                    headline = "أقوى تجربة مونتاج",
                    badgeText = "جديد",
                    template = tpl,
                    aspectMode = PhotoAspectMode.COVER_16_9
                )
            )
            assertEquals(1280, rendered.width)
            assertEquals(720, rendered.height)
            rendered.recycle()
        }
        val finalThumb = AiCreatorProjectBuilder.renderThumbnailStudioBitmap(
            backdrop, logo, ThumbnailStudioConfig(aspectMode = PhotoAspectMode.REEL_9_16)
        )
        assertEquals(1080, finalThumb.width)
        assertEquals(1920, finalThumb.height)
        val savedRes = runBlocking { AiCreatorProjectBuilder.saveThumbnailToDisk(storageManager, finalThumb) }
        assertTrue(savedRes is AppResult.Success)
        val outFile = (savedRes as AppResult.Success).data
        assertTrue(outFile.exists() && outFile.length() > 100L)
        outFile.delete()
        finalThumb.recycle()
        backdrop.recycle()
        logo.recycle()
    }

    @Test
    fun aiVideoCreatorViewModel_supportsAllSubStudiosConsentAndMultiTrackHandoff() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val storageManager = StorageWorkspaceManager(context, StorageStatsHelper(context))
        val mediaInspector = MediaInspector(context)
        val db = VidiohatakDatabase.getInstance(context)
        val projectManager = ProjectManager(RoomProjectRepository(db.studioProjectDao()))
        val exporter = MultiTrackVideoExporter(context, storageManager)

        val vm = AiVideoCreatorViewModel(
            appContext = context,
            storageManager = storageManager,
            mediaInspector = mediaInspector,
            projectManager = projectManager,
            aiDirectorService = AiVideoDirectorService(),
            multiTrackExporter = exporter,
            voiceoverRecorder = VoiceoverRecorder(context, storageManager)
        )

        val mtVm = MultiTrackStudioViewModel(
            appContext = context,
            storageManager = storageManager,
            mediaInspector = mediaInspector,
            projectManager = projectManager,
            exporter = exporter
        )

        // Cloud consent starts false and must be explicitly accepted
        assertFalse(vm.cloudAiConsentAccepted.value)
        vm.setCloudAiConsent(true)
        assertTrue(vm.cloudAiConsentAccepted.value)

        // Sub-studio switching across all 10 entries does not crash
        AiCreatorSubStudio.entries.forEach { studio ->
            vm.selectSubStudio(studio)
            assertEquals(studio, vm.activeSubStudio.value)
        }

        // Presentation slide + chart addition
        vm.selectSubStudio(AiCreatorSubStudio.PRESENTATION_STUDIO)
        val firstSlideId = vm.presentationConfig.value.slides.first().id
        vm.addChartItemToSlide(firstSlideId, "يناير", 120f)
        assertEquals(1, vm.presentationConfig.value.slides.first().chartItems.size)

        // Build state and hand off cleanly into MultiTrackStudioViewModel
        val builtState = vm.buildCurrentProjectState()
        assertNotNull(builtState)
        mtVm.loadExternalProject(builtState)
        delay(50)
        assertEquals(builtState.projectName, mtVm.project.value.projectName)
    }
}
