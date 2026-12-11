package com.example

import android.os.Looper
import com.vidiohatak.ai.SpeechVideoIntelligenceService
import com.vidiohatak.audioeditor.AndroidTtsSynthesizer
import com.vidiohatak.audioeditor.AudioFormatExporter
import com.vidiohatak.core.AppResult
import com.vidiohatak.data.RoomMediaLibraryRepository
import com.vidiohatak.data.RoomProjectRepository
import com.vidiohatak.data.VidiohatakDatabase
import com.vidiohatak.domain.DubbingProjectState
import com.vidiohatak.domain.DubbingSegment
import com.vidiohatak.domain.IntelligenceLanguageOption
import com.vidiohatak.domain.IntelligenceStudioTab
import com.vidiohatak.domain.OcrCategory
import com.vidiohatak.domain.OcrFrameHit
import com.vidiohatak.domain.TimelineTrackKind
import com.vidiohatak.domain.TranscriptSegment
import com.vidiohatak.domain.VideoIntelligenceIndex
import com.vidiohatak.domain.VideoSearchMatchSource
import com.vidiohatak.domain.VideoStudyBundle
import com.vidiohatak.media.MediaInspector
import com.vidiohatak.platform.StorageStatsHelper
import com.vidiohatak.projects.ProjectManager
import com.vidiohatak.storage.StorageWorkspaceManager
import com.vidiohatak.subtitle.SubtitleProcessor
import com.vidiohatak.ui.viewmodel.SpeechVideoIntelligenceViewModel
import com.vidiohatak.videoeditor.DubbingAudioSyncEngine
import com.vidiohatak.videoeditor.MultiTrackVideoExporter
import com.vidiohatak.videoeditor.SpeechIntelligenceStore
import com.vidiohatak.videoeditor.SubtitleBurnInProjectBuilder
import com.vidiohatak.videoeditor.VideoContentSearchEngine
import com.vidiohatak.videoeditor.VideoIntelligencePipeline
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SpeechVideoIntelligenceTest {

    @Test
    fun parseTranscriptJson_supportsArabicAndEnglishWithChunkOffsetAndSanitizesSpeakers() {
        val rawJson = """
            {
              "detectedLanguages": ["ar", "en"],
              "segments": [
                {
                  "startMs": 1200,
                  "endMs": 4800,
                  "text": "السلام عليكم. اليوم نشرح أهمية الصلاة في وقتها!",
                  "languageCode": "ar",
                  "speakerLabel": "متحدث 1"
                },
                {
                  "startMs": 5000,
                  "endMs": 9200,
                  "text": "Welcome everyone! Let us review Neural Networks today?",
                  "languageCode": "en",
                  "speakerLabel": "Dr. John Smith"
                },
                {
                  "startMs": 9500,
                  "endMs": 9500,
                  "text": "   ",
                  "languageCode": "en",
                  "speakerLabel": null
                }
              ]
            }
        """.trimIndent()

        val offset = 360_000L
        val (segments, langs) = SpeechVideoIntelligenceService.parseTranscriptJson(rawJson, offsetMs = offset)
        assertEquals(listOf("ar", "en"), langs)
        assertEquals(2, segments.size)

        val arSeg = segments[0]
        assertEquals(361_200L, arSeg.startMs)
        assertEquals(364_800L, arSeg.endMs)
        assertEquals("متحدث 1", arSeg.speakerLabel)

        val enSeg = segments[1]
        assertEquals(365_000L, enSeg.startMs)
        // Named person label must be sanitized to generic approximate label
        assertFalse(enSeg.speakerLabel.orEmpty().contains("John Smith"))
        assertTrue(enSeg.speakerLabel.orEmpty().contains("متحدث"))

        // Sentence splitting preserves timeline continuity across Arabic & English punctuation
        val split = SpeechVideoIntelligenceService.splitTranscriptIntoSentences(segments)
        assertEquals(4, split.size)
        assertEquals("السلام عليكم.", split[0].text)
        assertEquals("اليوم نشرح أهمية الصلاة في وقتها!", split[1].text)
        assertEquals("Welcome everyone!", split[2].text)
        assertEquals("Let us review Neural Networks today?", split[3].text)
        assertEquals(arSeg.startMs, split[0].startMs)
        assertEquals(arSeg.endMs, split[1].endMs)
        assertEquals(enSeg.startMs, split[2].startMs)
        assertEquals(enSeg.endMs, split[3].endMs)
    }

    @Test
    fun srtAndWebVttExportAndParseRoundTrip_worksForArabicAndEnglish() {
        val context = RuntimeEnvironment.getApplication()
        val storageManager = StorageWorkspaceManager(context, StorageStatsHelper(context))
        val subtitleProcessor = SubtitleProcessor(storageManager)

        val segments = listOf(
            TranscriptSegment(
                id = "1",
                index = 1,
                startMs = 1_000L,
                endMs = 4_500L,
                text = "مرحباً بكم في الدرس الأول",
                languageCode = "ar",
                translatedText = "Welcome to lesson one"
            ),
            TranscriptSegment(
                id = "2",
                index = 2,
                startMs = 5_000L,
                endMs = 8_750L,
                text = "This section covers Android Kotlin testing.",
                languageCode = "en",
                translatedText = "هذا القسم يغطي اختبارات كوتلن"
            )
        )

        val originalCues = SubtitleBurnInProjectBuilder.toSubtitleCues(segments, preferTranslation = false)
        val srt = subtitleProcessor.toSrtString(originalCues)
        val vtt = subtitleProcessor.toVttString(originalCues)
        assertTrue(vtt.startsWith("WEBVTT"))

        val parsedSrt = subtitleProcessor.parse(srt)
        val parsedVtt = subtitleProcessor.parse(vtt)
        assertEquals(2, parsedSrt.size)
        assertEquals(2, parsedVtt.size)
        assertEquals("مرحباً بكم في الدرس الأول", parsedSrt[0].text)
        assertEquals("This section covers Android Kotlin testing.", parsedVtt[1].text)
        assertEquals(1_000L, parsedSrt[0].startMs)
        assertEquals(8_750L, parsedVtt[1].endMs)

        val translatedCues = SubtitleBurnInProjectBuilder.toSubtitleCues(segments, preferTranslation = true)
        assertEquals("Welcome to lesson one", translatedCues[0].text)
        assertEquals("هذا القسم يغطي اختبارات كوتلن", translatedCues[1].text)

        val burnInProject = SubtitleBurnInProjectBuilder.buildBurnInProject(
            videoUri = "file:///lecture.mp4",
            videoTitle = "درس تطبيقي",
            durationMs = 10_000L,
            segments = segments,
            preferTranslation = true
        )
        val subtitleTrack = burnInProject.tracks.first { it.kind == TimelineTrackKind.SUBTITLES }
        assertEquals(2, subtitleTrack.clips.size)
        assertEquals("Welcome to lesson one", subtitleTrack.clips[0].textContent)
    }

    @Test
    fun contentSearchEngine_matchesArabicWithDiacriticsNormalizationAndEnglishCaseInsensitive() {
        val indexAr = VideoIntelligenceIndex(
            videoUri = "content://videos/fiqh_01",
            videoTitle = "محاضرة الفقه",
            durationMs = 120_000L,
            detectedLanguages = listOf("ar"),
            transcriptSegments = listOf(
                TranscriptSegment(
                    id = "s1",
                    index = 1,
                    startMs = 14_500L,
                    endMs = 19_000L,
                    text = "تحدّثنا أولاً عن أهمية الصَّلَاةِ في حياة المسلم.",
                    languageCode = "ar"
                )
            ),
            ocrHits = listOf(
                OcrFrameHit(
                    id = "o1",
                    timestampMs = 45_000L,
                    detectedText = "عنوان الشريحة: شروط الصلاه وأركانها",
                    category = OcrCategory.SLIDE,
                    thumbnailPath = "/tmp/ocr_thumb_45000.jpg"
                )
            )
        )
        val indexEn = VideoIntelligenceIndex(
            videoUri = "content://videos/ml_101",
            videoTitle = "AI Lecture",
            durationMs = 180_000L,
            detectedLanguages = listOf("en"),
            transcriptSegments = listOf(
                TranscriptSegment(
                    id = "e1",
                    index = 1,
                    startMs = 22_000L,
                    endMs = 27_000L,
                    text = "Supervised Machine Learning uses labeled datasets.",
                    languageCode = "en"
                )
            ),
            ocrHits = listOf(
                OcrFrameHit(
                    id = "oe1",
                    timestampMs = 60_000L,
                    detectedText = "MODULE 2: MACHINE LEARNING PIPELINE",
                    category = OcrCategory.TITLE,
                    thumbnailPath = "/tmp/ocr_ml_60000.jpg"
                )
            )
        )

        // Arabic query "الصلاة" must hit diacriticized speech ("الصَّلَاةِ") and taa-marbuta/haa OCR ("الصلاه")
        val arHits = VideoContentSearchEngine.search("الصلاة", listOf(indexAr, indexEn))
        assertEquals(2, arHits.size)
        assertTrue(arHits.any { it.source == VideoSearchMatchSource.SPEECH && it.timestampMs == 14_500L && it.thumbnailPath == "/tmp/ocr_thumb_45000.jpg" })
        assertTrue(arHits.any { it.source == VideoSearchMatchSource.OCR && it.timestampMs == 45_000L && it.thumbnailPath == "/tmp/ocr_thumb_45000.jpg" })

        // English case-insensitive query across speech and OCR
        val enHits = VideoContentSearchEngine.search("machine learning", listOf(indexAr, indexEn))
        assertEquals(2, enHits.size)
        assertTrue(enHits.any { it.source == VideoSearchMatchSource.SPEECH && it.timestampMs == 22_000L })
        assertTrue(enHits.any { it.source == VideoSearchMatchSource.OCR && it.timestampMs == 60_000L })

        // Empty or unmatched query returns empty safely
        assertTrue(VideoContentSearchEngine.search("   ", listOf(indexAr, indexEn)).isEmpty())
        assertTrue(VideoContentSearchEngine.search("Quantum Gravity", listOf(indexAr, indexEn)).isEmpty())
    }

    @Test
    fun summaryQaLectureAndStudyParsers_preserveGroundedTimestampsAndRejectFabrication() {
        val summaryRaw = """
            {
              "shortSummary": "يشرح الفيديو أساسيات البرمجة المتزامنة.",
              "detailedSummary": "عرض تفصيلي للخيوط والـ Coroutines مع أمثلة تطبيقية باللغتين العربية والإنجليزية.",
              "keyPoints": ["استخدام Dispatchers.IO", "تجنب حجب واجهة المستخدم"],
              "chapters": [
                {"timestampMs": 0, "title": "المقدمة", "summary": "نظرة عامة"},
                {"timestampMs": 65000, "title": "Coroutines Demo", "summary": "مثال عملي"}
              ],
              "mainHeadings": ["المقدمة", "Coroutines"],
              "keywords": ["Kotlin", "Coroutines", "التزامن"],
              "importantTimestamps": [
                {"timestampMs": 65000, "title": "نقطة مهمة: معالجة الأخطاء", "summary": ""}
              ]
            }
        """.trimIndent()
        val summary = SpeechVideoIntelligenceService.parseSummaryJson(summaryRaw, "gemini-4-hydrogen")
        assertEquals("يشرح الفيديو أساسيات البرمجة المتزامنة.", summary.shortSummary)
        assertEquals(2, summary.chapters.size)
        assertEquals(65_000L, summary.chapters[1].timestampMs)
        assertEquals(3, summary.keywords.size)

        // Grounded QA answer keeps timestamps
        val qaGroundedRaw = """
            {
              "answer": "ذكر المحاضر استخدام Dispatchers.IO عند الدقيقة 01:05.",
              "groundedInContent": true,
              "supportingTimestampsMs": [65000, 12000],
              "insufficientContextNote": null
            }
        """.trimIndent()
        val qaGrounded = SpeechVideoIntelligenceService.parseQaJson("ما هو Dispatcher المستخدم؟", qaGroundedRaw)
        assertTrue(qaGrounded.groundedInContent)
        assertEquals(listOf(12_000L, 65_000L), qaGrounded.supportingTimestampsMs)

        // Ungrounded QA clears any timestamps and preserves disclaimer
        val qaUngroundedRaw = """
            {
              "answer": "لا تتوفر معلومة حول سعر التذكرة داخل محتوى هذا الفيديو.",
              "groundedInContent": false,
              "supportingTimestampsMs": [5000],
              "insufficientContextNote": "المعلومة غير واردة في التفريغ أو OCR."
            }
        """.trimIndent()
        val qaUngrounded = SpeechVideoIntelligenceService.parseQaJson("كم سعر التذكرة؟", qaUngroundedRaw)
        assertFalse(qaUngrounded.groundedInContent)
        assertTrue(qaUngrounded.supportingTimestampsMs.isEmpty())
        assertNotNull(qaUngrounded.insufficientContextNote)

        // Lecture mode + Markdown/TXT formatting
        val lectureRaw = """
            {
              "speakerModeDisclosure": "تسميات المتحدثين تقريبية فقط.",
              "topics": ["هندسة البرمجيات", "Software Testing"],
              "qaItems": [
                {"question": "Why Robolectric?", "answer": "Fast local JVM unit testing.", "timestampMs": 40000}
              ],
              "actionItems": ["كتابة اختبارات الوحدة باللغتين"],
              "timelineIndex": [
                {"timestampMs": 40000, "title": "فقرة الأسئلة", "summary": "نقاش الاختبارات"}
              ]
            }
        """.trimIndent()
        val lecture = SpeechVideoIntelligenceService.parseLectureJson(lectureRaw)
        assertEquals(2, lecture.topics.size)
        assertEquals(1, lecture.qaItems.size)
        val md = VideoIntelligencePipeline.formatLectureNotesContent("محاضرة 1", lecture, emptyList(), asMarkdown = true)
        assertTrue(md.contains("# ملاحظات المحاضرة: محاضرة 1"))
        assertTrue(md.contains("## الأسئلة والأجوبة"))

        // Study kit parser
        val studyRaw = """
            {
              "quizQuestions": [
                {
                  "question": "What does Dispatchers.IO handle?",
                  "options": ["UI Drawing", "Disk and Network I/O", "Bootloader"],
                  "correctIndex": 1,
                  "explanation": "تم شرحه عند الدقيقة 01:05",
                  "timestampMs": 65000
                }
              ],
              "flashcards": [
                {"frontPrompt": "Coroutine Scope", "backAnswer": "نطاق إدارة دورة حياة المهام", "timestampMs": 12000}
              ],
              "concepts": [
                {"term": "OCR", "summary": "استخراج النص الظاهر من الإطارات", "timestampMs": 30000}
              ]
            }
        """.trimIndent()
        val studyKit = SpeechVideoIntelligenceService.parseStudyKitJson("file:///v.mp4", studyRaw)
        assertEquals(1, studyKit.quizQuestions.size)
        assertEquals(1, studyKit.quizQuestions[0].correctIndex)
        assertEquals(1, studyKit.flashcards.size)
        assertEquals(1, studyKit.concepts.size)
    }

    @Test
    fun dubbingAudioSyncAndProjectBuilder_alignsPcmAndKeepsOriginalAudioTrackIndependent() {
        val sampleRate = 1000 // low deterministic sample rate for unit math
        val seg1 = DubbingSegment(
            id = "d1",
            index = 1,
            startMs = 1_000L,
            endMs = 2_000L,
            originalText = "Hello",
            translatedText = "مرحباً"
        )
        // Generate 800ms stereo tone (~1600 shorts)
        val tone1 = ShortArray(800 * 2) { 5000 }
        val seg2 = DubbingSegment(
            id = "d2",
            index = 2,
            startMs = 2_500L,
            endMs = 3_500L,
            originalText = "World",
            translatedText = "أهلاً بكم"
        )
        // Generate 1300ms stereo tone -> exceeds 1000ms window by 30%, triggers speed compression fit
        val tone2 = ShortArray(1300 * 2) { 3000 }

        val timeline = DubbingAudioSyncEngine.alignSegmentsToTimelinePcm(
            sampleRate = sampleRate,
            totalDurationMs = 4_000L,
            segmentSamples = listOf(seg1 to tone1, seg2 to tone2)
        )
        assertEquals(4_000 * 2, timeline.size)
        // Before 1000ms is silent
        assertEquals(0, timeline[500 * 2].toInt())
        // At 1200ms (inside seg1) amplitude is ~5000
        assertEquals(5000, timeline[1200 * 2].toInt())
        // At 2100ms (gap between seg1 and seg2) silent
        assertEquals(0, timeline[2100 * 2].toInt())
        // At 2800ms (inside compressed seg2) amplitude is non-zero (~3000)
        assertTrue(abs(timeline[2800 * 2].toInt()) > 2500)

        // Multi-track dubbing project keeps ORIGINAL_AUDIO separate from MAIN_VIDEO and VOICEOVER
        val state = DubbingProjectState(
            targetLanguage = IntelligenceLanguageOption.ENGLISH,
            originalAudioVolume = 0.2f,
            muteOriginalAudio = true,
            dubbedAudioVolume = 1.1f
        )
        val project = DubbingAudioSyncEngine.buildDubbedVideoProject(
            videoUri = "file:///orig.mp4",
            videoTitle = "Demo",
            durationMs = 4_000L,
            syncedDubAudioUri = "file:///dub.m4a",
            state = state
        )
        val mainTrack = project.tracks.first { it.kind == TimelineTrackKind.MAIN_VIDEO }
        val origTrack = project.tracks.first { it.kind == TimelineTrackKind.ORIGINAL_AUDIO }
        val dubTrack = project.tracks.first { it.kind == TimelineTrackKind.VOICEOVER }

        assertFalse(mainTrack.clips.first().hasAudio)
        assertTrue(origTrack.isMuted)
        assertEquals(0.2f, origTrack.volume, 0.001f)
        assertFalse(dubTrack.isMuted)
        assertEquals(1.1f, dubTrack.volume, 0.001f)
        assertEquals("file:///dub.m4a", dubTrack.clips.first().mediaUri)
    }

    @Test
    fun speechIntelligenceStoreAndViewModel_persistIndexesStudyStateAndRespectConsentGate(): Unit = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val storageManager = StorageWorkspaceManager(context, StorageStatsHelper(context))
        val mediaInspector = MediaInspector(context)
        val db = VidiohatakDatabase.getInstance(context)
        val projectManager = ProjectManager(RoomProjectRepository(db.studioProjectDao()))
        val mediaRepo = RoomMediaLibraryRepository(
            metadataDao = db.mediaMetadataDao(),
            categoryDao = db.mediaCategoryDao(),
            bookmarkDao = db.mediaBookmarkDao(),
            playlistDao = db.localPlaylistDao(),
            linkedFolderDao = db.linkedFolderDao()
        )
        val store = SpeechIntelligenceStore(context)

        val sampleUri = "content://test/intelligence_study_video"
        val sampleIndex = VideoIntelligenceIndex(
            videoUri = sampleUri,
            videoTitle = "درس العلوم",
            durationMs = 95_000L,
            detectedLanguages = listOf("ar", "en"),
            transcriptSegments = listOf(
                TranscriptSegment(
                    id = "seg1",
                    index = 1,
                    startMs = 10_000L,
                    endMs = 15_000L,
                    text = "تفاعل البناء الضوئي Photosynthesis",
                    languageCode = "ar"
                )
            ),
            ocrHits = listOf(
                OcrFrameHit(
                    id = "ocr1",
                    timestampMs = 12_000L,
                    detectedText = "البناء الضوئي",
                    category = OcrCategory.EDUCATION
                )
            )
        )
        store.saveIndexes(listOf(sampleIndex))
        store.syncIndexToLibrary(sampleIndex, mediaRepo)

        val reloadedIndexes = SpeechIntelligenceStore(context).loadIndexes()
        assertTrue(reloadedIndexes.any { it.videoUri == sampleUri && it.transcriptSegments.size == 1 && it.ocrHits.size == 1 })
        val metadata = mediaRepo.getMetadata(sampleUri)
        assertNotNull(metadata)
        assertTrue(metadata!!.indexedTranscriptText.contains("البناء الضوئي"))
        assertTrue(metadata.indexedScreenText.contains("البناء الضوئي"))

        val vm = SpeechVideoIntelligenceViewModel(
            appContext = context,
            storageManager = storageManager,
            mediaInspector = mediaInspector,
            projectManager = projectManager,
            subtitleProcessor = SubtitleProcessor(storageManager),
            audioFormatExporter = AudioFormatExporter(context, storageManager),
            ttsSynthesizer = AndroidTtsSynthesizer(context, storageManager, AudioFormatExporter(context, storageManager)),
            multiTrackExporter = MultiTrackVideoExporter(context, storageManager),
            intelligenceService = SpeechVideoIntelligenceService(),
            store = store,
            mediaLibraryRepository = mediaRepo
        )
        suspend fun waitUntil(timeoutMs: Long = 3_000L, predicate: suspend () -> Boolean) {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                if (predicate()) return
                delay(40)
            }
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }

        waitUntil { vm.indexedVideos.value.isNotEmpty() }

        // All 9 tabs switch cleanly without crashes
        IntelligenceStudioTab.entries.forEach { tab ->
            vm.selectTab(tab)
            assertEquals(tab, vm.activeTab.value)
        }

        // Cloud consent starts false and must be explicitly accepted
        assertFalse(vm.cloudConsentGranted.value)
        vm.grantCloudConsent(true)
        assertTrue(vm.cloudConsentGranted.value)

        // Cross-video bilingual search finds the indexed sample immediately
        vm.searchVideoContent("Photosynthesis")
        assertEquals(1, vm.searchMatches.value.size)
        vm.searchVideoContent("البناء الضوئي")
        assertEquals(2, vm.searchMatches.value.size)

        // Study mode: A-B loop & persistent notes/concepts/quiz
        vm.loadVideo(sampleUri)
        waitUntil { vm.selectedVideoUri.value == sampleUri }
        vm.updateStudyPlayhead(24_000L)
        vm.setStudyLoopA()
        vm.updateStudyPlayhead(38_000L)
        vm.setStudyLoopB()
        assertTrue(vm.studyLoopEnabled.value)
        vm.addStudyNote("مراجعة معادلة البناء الضوئي", excerptText = "تفاعل البناء الضوئي")
        vm.saveStudyConcept("Chlorophyll", "الصبغة الخضراء المسؤولة عن امتصاص الضوء")
        waitUntil {
            val b = SpeechIntelligenceStore(context).loadStudyBundles()[sampleUri]
            b != null && b.notes.isNotEmpty() && b.concepts.isNotEmpty()
        }

        val reloadedBundles = SpeechIntelligenceStore(context).loadStudyBundles()
        val bundle: VideoStudyBundle? = reloadedBundles[sampleUri]
        assertNotNull(bundle)
        assertEquals(1, bundle!!.notes.size)
        assertEquals(38_000L, bundle.notes[0].timestampMs)
        assertEquals(1, bundle.concepts.size)
        assertEquals("Chlorophyll", bundle.concepts[0].term)

        // Sentence edit and export TXT file verification
        vm.updateTranscriptSegment(
            id = sampleIndex.transcriptSegments.first().id,
            newText = "نص مراجع ومصحح",
            newStartMs = 10_000L,
            newEndMs = 16_000L,
            newTranslation = "Reviewed text"
        )
        assertEquals("نص مراجع ومصحح", vm.transcriptSegments.value.first().text)

        val txtResult = VideoIntelligencePipeline.exportTranscriptTxtFile(
            storageManager = storageManager,
            videoTitle = "درس العلوم",
            segments = vm.transcriptSegments.value
        )
        assertTrue(txtResult is AppResult.Success)
        val txtFile = (txtResult as AppResult.Success).data
        assertTrue(txtFile.exists() && txtFile.readText(Charsets.UTF_8).contains("نص مراجع ومصحح"))
        txtFile.delete()
    }
}
