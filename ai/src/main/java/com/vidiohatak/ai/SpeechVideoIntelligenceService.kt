package com.vidiohatak.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerationConfig
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.SpeechMetadata
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.vidiohatak.core.AppResult
import com.vidiohatak.core.Formatters
import com.vidiohatak.domain.IntelligenceCapabilityDisclosure
import com.vidiohatak.domain.IntelligenceLanguageOption
import com.vidiohatak.domain.LectureQaItem
import com.vidiohatak.domain.OcrCategory
import com.vidiohatak.domain.OcrFrameHit
import com.vidiohatak.domain.SpeakerLectureReport
import com.vidiohatak.domain.StudyConcept
import com.vidiohatak.domain.StudyFlashcard
import com.vidiohatak.domain.StudyQuizQuestion
import com.vidiohatak.domain.TranscriptSegment
import com.vidiohatak.domain.VideoChapterMarker
import com.vidiohatak.domain.VideoQaAnswer
import com.vidiohatak.domain.VideoSummaryResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class OcrSampledFrame(
    val timestampMs: Long,
    val bitmap: Bitmap,
    val thumbnailPath: String? = null
)

data class GeneratedStudyKitResult(
    val quizQuestions: List<StudyQuizQuestion>,
    val flashcards: List<StudyFlashcard>,
    val concepts: List<StudyConcept>
)

/**
 * Firebase AI Logic service for Speech & Video Intelligence Studio:
 * - Audio Speech-to-Text with timestamps & generic speaker turn labels
 * - Multimodal Frame OCR (Arabic + English + mixed scripts on screen)
 * - Segment-aligned translation for Subtitles & Dubbing
 * - Grounded Summarizer, Ask About Video (strictly non-hallucinating), Speaker/Lecture analyzer, Study Kit generator
 * - Optional Gemini Cloud TTS (single-speaker WAV output)
 */
class SpeechVideoIntelligenceService {

    private val transcriptSchema = Schema.obj(
        properties = mapOf(
            "detectedLanguages" to Schema.array(Schema.string("ISO language code e.g. ar, en")),
            "segments" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "startMs" to Schema.integer("Segment start time in milliseconds relative to this audio chunk"),
                        "endMs" to Schema.integer("Segment end time in milliseconds relative to this audio chunk"),
                        "text" to Schema.string("Accurate verbatim spoken transcription"),
                        "languageCode" to Schema.string("ISO language code such as ar or en"),
                        "speakerLabel" to Schema.string(
                            "Generic speaker label like متحدث 1 or متحدث 2 only when speaker changes, NEVER a real person name",
                            nullable = true
                        )
                    ),
                    optionalProperties = listOf("speakerLabel")
                )
            )
        )
    )

    private val ocrSchema = Schema.obj(
        properties = mapOf(
            "hits" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "timestampMs" to Schema.integer("Frame timestamp in milliseconds"),
                        "detectedText" to Schema.string("Legible on-screen text extracted verbatim"),
                        "category" to Schema.enumeration(OcrCategory.entries.map { it.name }, "Visual text category")
                    )
                )
            )
        )
    )

    private val translationSchema = Schema.obj(
        properties = mapOf(
            "items" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "id" to Schema.string("Exact segment id"),
                        "translatedText" to Schema.string("Accurate natural translation preserving meaning")
                    )
                )
            )
        )
    )

    private val summarySchema = Schema.obj(
        properties = mapOf(
            "shortSummary" to Schema.string("Concise 2-3 sentence Arabic summary"),
            "detailedSummary" to Schema.string("Comprehensive structured Arabic summary strictly based on provided content"),
            "keyPoints" to Schema.array(Schema.string("Key takeaway bullet")),
            "mainHeadings" to Schema.array(Schema.string("Main heading / section title")),
            "keywords" to Schema.array(Schema.string("Important keyword or topic tag")),
            "chapters" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "timestampMs" to Schema.integer("Timestamp in ms"),
                        "title" to Schema.string("Chapter title"),
                        "summary" to Schema.string("Short chapter description")
                    )
                )
            ),
            "importantTimestamps" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "timestampMs" to Schema.integer("Timestamp in ms"),
                        "title" to Schema.string("Important moment label"),
                        "summary" to Schema.string("Why this moment matters")
                    )
                )
            )
        )
    )

    private val qaSchema = Schema.obj(
        properties = mapOf(
            "groundedInContent" to Schema.boolean("True ONLY if answer is explicitly supported by transcript or OCR; false otherwise"),
            "answer" to Schema.string("Arabic answer grounded strictly in video content, or clear statement that info is absent"),
            "supportingTimestampsMs" to Schema.array(Schema.integer("Supporting timestamps in ms from transcript/OCR")),
            "insufficientContextNote" to Schema.string("Optional note if the video does not clearly mention the topic", nullable = true)
        ),
        optionalProperties = listOf("insufficientContextNote")
    )

    private val lectureSchema = Schema.obj(
        properties = mapOf(
            "speakerModeDisclosure" to Schema.string("Clear Arabic disclosure noting speaker labels are approximate and never attributed to real names"),
            "topics" to Schema.array(Schema.string("Lecture or discussion topic")),
            "qaItems" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "question" to Schema.string("Question raised in video"),
                        "answer" to Schema.string("Answer stated in video"),
                        "timestampMs" to Schema.integer("Timestamp in ms")
                    )
                )
            ),
            "actionItems" to Schema.array(Schema.string("Extracted task or action item")),
            "timelineIndex" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "timestampMs" to Schema.integer("Timestamp in ms"),
                        "title" to Schema.string("Topic or section heading"),
                        "summary" to Schema.string("Brief note")
                    )
                )
            )
        )
    )

    private val studyKitSchema = Schema.obj(
        properties = mapOf(
            "quizQuestions" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "question" to Schema.string("Review question grounded in the video"),
                        "options" to Schema.array(Schema.string("3 or 4 answer choices")),
                        "correctIndex" to Schema.integer("Zero-based index of the correct option"),
                        "explanation" to Schema.string("Brief explanation citing the video content"),
                        "timestampMs" to Schema.integer("Supporting timestamp in ms", nullable = true)
                    ),
                    optionalProperties = listOf("timestampMs")
                )
            ),
            "flashcards" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "frontPrompt" to Schema.string("Term or question on front of card"),
                        "backAnswer" to Schema.string("Concise answer/explanation on back"),
                        "timestampMs" to Schema.integer("Supporting timestamp in ms", nullable = true)
                    ),
                    optionalProperties = listOf("timestampMs")
                )
            ),
            "concepts" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "term" to Schema.string("Key concept title"),
                        "summary" to Schema.string("Clear explanation from video"),
                        "timestampMs" to Schema.integer("Supporting timestamp in ms", nullable = true)
                    ),
                    optionalProperties = listOf("timestampMs")
                )
            )
        )
    )

    private fun structuredConfig(schema: Schema, level: ThinkingLevel, maxTokens: Int = 8192): GenerationConfig =
        generationConfig {
            responseMimeType = "application/json"
            responseSchema = schema
            maxOutputTokens = maxTokens
            thinkingConfig = thinkingConfig { thinkingLevel = level }
        }

    private fun buildModel(modelName: String, schema: Schema, level: ThinkingLevel, systemText: String): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = structuredConfig(schema, level),
            systemInstruction = content { text(systemText) }
        )

    private suspend fun executeStructured(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        promptContent: com.google.firebase.ai.type.Content,
        primaryTimeoutMs: Long = 35_000L,
        fallbackTimeoutMs: Long = 45_000L
    ): AppResult<Pair<String, String>> {
        suspend fun runStream(model: GenerativeModel, timeoutMs: Long): String {
            return withTimeout(timeoutMs) {
                val sb = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    currentCoroutineContext().ensureActive()
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString()
            }
        }

        return try {
            val raw = runStream(primary, primaryTimeoutMs)
            if (raw.isBlank()) AppResult.Error("لم يُرجع النموذج استجابة صالحة.")
            else AppResult.Success(raw to IntelligenceCapabilityDisclosure.PRIMARY_MODEL)
        } catch (ce: CancellationException) {
            throw ce
        } catch (primaryErr: Exception) {
            if (primaryErr is TimeoutCancellationException || primaryErr is QuotaExceededException ||
                primaryErr is ServerException || primaryErr is RequestTimeoutException
            ) {
                try {
                    val rawFallback = runStream(fallback, fallbackTimeoutMs)
                    if (rawFallback.isBlank()) AppResult.Error("تعذر الحصول على استجابة من النموذج الاحتياطي.")
                    else AppResult.Success(rawFallback to IntelligenceCapabilityDisclosure.FALLBACK_MODEL)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (fallbackErr: Exception) {
                    AppResult.Error(mapAiError(fallbackErr), fallbackErr)
                }
            } else {
                AppResult.Error(mapAiError(primaryErr), primaryErr)
            }
        }
    }

    suspend fun transcribeAudioChunk(
        audioBytes: ByteArray,
        mimeType: String,
        chunkOffsetMs: Long,
        language: IntelligenceLanguageOption,
        includeSpeakerTurns: Boolean
    ): AppResult<Pair<List<TranscriptSegment>, List<String>>> {
        if (audioBytes.isEmpty()) return AppResult.Error("ملف الصوت المستخرج فارغ.")
        val sys = "أنت نظام تفريغ صوتي دقيق ثنائي ومتعدد اللغات. " +
            "فرّغ الكلام الفعلي بدقة ولا تختلق كلمات غير منطوقة. " +
            "التوقيت startMs و endMs يبدأ من 0 داخل هذا المقطع الصوتي المرسل."
        val primary = buildModel(IntelligenceCapabilityDisclosure.PRIMARY_MODEL, transcriptSchema, ThinkingLevel.LOW, sys)
        val fallback = buildModel(IntelligenceCapabilityDisclosure.FALLBACK_MODEL, transcriptSchema, ThinkingLevel.MINIMAL, sys)

        val langInstr = if (language == IntelligenceLanguageOption.AUTO) {
            "تعرّف تلقائياً على اللغة المنطوقة (العربية، الإنجليزية، أو غيرهما) وأعد كل جملة في لغتها الأصلية."
        } else {
            "اللغة الأساسية المتوقعة هي ${language.labelAr} (${language.code}) مع الحفاظ على أي مصطلحات منطوقة بلغة أخرى كما هي."
        }
        val speakerInstr = if (includeSpeakerTurns) {
            "عند تغيّر نبرة المتحدث، أضف تسمية تقريبية عامة مثل «متحدث 1» و«متحدث 2» فقط، وممنوع منعاً باتاً تخمين أو كتابة اسم شخص حقيقي."
        } else {
            "اترك speakerLabel فارغاً (null)."
        }

        val prompt = content {
            inlineData(audioBytes, mimeType)
            text(
                "قم بتفريغ الملف الصوتي المرفق إلى جمل متسلسلة مع الطوابع الزمنية الدقيقة بالملي ثانية.\n" +
                    "$langInstr\n$speakerInstr\nأرجع النتيجة بصيغة JSON المطابقة للمخطط فقط."
            )
        }

        return when (val res = executeStructured(primary, fallback, prompt, 40_000L, 50_000L)) {
            is AppResult.Success -> {
                val (segments, langs) = parseTranscriptJson(res.data.first, chunkOffsetMs)
                if (segments.isEmpty()) {
                    AppResult.Error("لم يتم رصد كلام واضح قابل للتفريغ في هذا المقطع الصوتي.")
                } else {
                    AppResult.Success(segments to langs)
                }
            }
            is AppResult.Error -> res
        }
    }

    suspend fun recognizeFramesOcr(
        frames: List<OcrSampledFrame>,
        languageHint: IntelligenceLanguageOption
    ): AppResult<List<OcrFrameHit>> {
        if (frames.isEmpty()) return AppResult.Error("لا توجد إطارات مستخرجة للفحص البصري.")
        val sys = "أنت محرك OCR دقيق لتحليل إطارات الفيديو باللغتين العربية والإنجليزية. " +
            "استخرج فقط النصوص المقروءة بوضوح على الشاشة (العناوين، الشرائح، اللافتات، الترجمات، السبورة) " +
            "ولا تخمن أبداً كلمات مطموسة أو غير واضحة."
        val primary = buildModel(IntelligenceCapabilityDisclosure.PRIMARY_MODEL, ocrSchema, ThinkingLevel.LOW, sys)
        val fallback = buildModel(IntelligenceCapabilityDisclosure.FALLBACK_MODEL, ocrSchema, ThinkingLevel.MINIMAL, sys)

        val thumbByTs = frames.associate { it.timestampMs to it.thumbnailPath }
        val prompt = content {
            frames.forEach { frame ->
                image(frame.bitmap)
                text("الإطار عند الطابع الزمني timestampMs = ${frame.timestampMs}")
            }
            text(
                "حلّل الإطارات أعلاه (تلميح اللغة: ${languageHint.labelAr}) واستخرج كل نص مقروء بوضوح مع تصنيفه وtimestampMs المطابق لأقرب إطار."
            )
        }

        return when (val res = executeStructured(primary, fallback, prompt, 35_000L, 45_000L)) {
            is AppResult.Success -> AppResult.Success(parseOcrJson(res.data.first, thumbByTs))
            is AppResult.Error -> res
        }
    }

    suspend fun translateTranscriptSegments(
        segments: List<TranscriptSegment>,
        targetLanguage: IntelligenceLanguageOption
    ): AppResult<Map<String, String>> {
        if (segments.isEmpty()) return AppResult.Error("لا توجد جمل مفرغة للترجمة.")
        val sys = "أنت مترجم احترافي للنصوص والترجمات والملفات الصوتية. ترجم بدقة وأمانة إلى اللغة المطلوبة مع الحفاظ على الإيجاز الطبيعي المتناسب مع التوقيت."
        val primary = buildModel(IntelligenceCapabilityDisclosure.PRIMARY_MODEL, translationSchema, ThinkingLevel.LOW, sys)
        val fallback = buildModel(IntelligenceCapabilityDisclosure.FALLBACK_MODEL, translationSchema, ThinkingLevel.MINIMAL, sys)

        val payload = JSONArray().apply {
            segments.forEach { seg ->
                put(JSONObject().apply {
                    put("id", seg.id)
                    put("text", seg.text)
                })
            }
        }
        val prompt = content {
            text(
                "ترجم كل عنصر في القائمة التالية إلى ${targetLanguage.labelAr} (${targetLanguage.code}) مع إرجاع نفس الـ id لكل عنصر:\n$payload"
            )
        }

        return when (val res = executeStructured(primary, fallback, prompt)) {
            is AppResult.Success -> {
                val map = parseTranslationsJson(res.data.first)
                if (map.isEmpty()) AppResult.Error("تعذر تحليل الترجمات الناتجة.") else AppResult.Success(map)
            }
            is AppResult.Error -> res
        }
    }

    suspend fun summarizeVideoContent(
        videoTitle: String,
        transcriptSegments: List<TranscriptSegment>,
        ocrHits: List<OcrFrameHit>
    ): AppResult<VideoSummaryResult> {
        val contextBlock = buildGroundedContext(videoTitle, transcriptSegments, ocrHits)
        if (contextBlock.isBlank()) {
            return AppResult.Error("يجب تشغيل التفريغ النصي أو استخراج النصوص المرئية OCR أولاً ليتوفر محتوى حقيقي للتلخيص.")
        }
        val sys = "أنت محلل محتوى فيديو تعليمي وإعلامي باللغة العربية. " +
            "لخّص حصراً ما ورد في التفريغ والنصوص الظاهرة في الفيديو مع ذكر الطوابع الزمنية الفعلية دون اختلاق."
        val primary = buildModel(IntelligenceCapabilityDisclosure.PRIMARY_MODEL, summarySchema, ThinkingLevel.LOW, sys)
        val fallback = buildModel(IntelligenceCapabilityDisclosure.FALLBACK_MODEL, summarySchema, ThinkingLevel.MINIMAL, sys)

        val prompt = content {
            text("أنشئ ملخصاً قصيراً ومفصلاً وأبرز النقاط والفصول والطوابع المهمة والعناوين والكلمات المفتاحية من المحتوى التالي فقط:\n\n$contextBlock")
        }
        return when (val res = executeStructured(primary, fallback, prompt)) {
            is AppResult.Success -> AppResult.Success(parseSummaryJson(res.data.first, res.data.second))
            is AppResult.Error -> res
        }
    }

    suspend fun askAboutVideo(
        question: String,
        videoTitle: String,
        transcriptSegments: List<TranscriptSegment>,
        ocrHits: List<OcrFrameHit>
    ): AppResult<VideoQaAnswer> {
        val cleanQ = question.trim()
        if (cleanQ.isBlank()) return AppResult.Error("اكتب سؤالك عن الفيديو أولاً.")
        val contextBlock = buildGroundedContext(videoTitle, transcriptSegments, ocrHits)
        if (contextBlock.isBlank()) {
            return AppResult.Error("لا يوجد تفريغ نصي أو نص OCR مفهرس لهذا الفيديو بعد. نفّذ التفريغ أو OCR أولاً.")
        }

        val sys = "أنت مساعد إجابة موثّق عن محتوى الفيديو فقط. " +
            "ممنوع منعاً باتاً اختلاق أي معلومة غير موجودة في النص المرفق. " +
            "إذا لم تجد إجابة واضحة في التفريغ أو OCR، اجعل groundedInContent = false وصرّح صراحةً أن الفيديو لا يحتوي على هذه المعلومة."
        val primary = buildModel(IntelligenceCapabilityDisclosure.PRIMARY_MODEL, qaSchema, ThinkingLevel.LOW, sys)
        val fallback = buildModel(IntelligenceCapabilityDisclosure.FALLBACK_MODEL, qaSchema, ThinkingLevel.MINIMAL, sys)

        val prompt = content {
            text("محتوى الفيديو الموثق:\n$contextBlock\n\nسؤال المستخدم: $cleanQ")
        }
        return when (val res = executeStructured(primary, fallback, prompt)) {
            is AppResult.Success -> AppResult.Success(parseQaJson(cleanQ, res.data.first, res.data.second))
            is AppResult.Error -> res
        }
    }

    suspend fun analyzeSpeakerLecture(
        videoTitle: String,
        transcriptSegments: List<TranscriptSegment>,
        ocrHits: List<OcrFrameHit>
    ): AppResult<SpeakerLectureReport> {
        val contextBlock = buildGroundedContext(videoTitle, transcriptSegments, ocrHits)
        if (contextBlock.isBlank()) {
            return AppResult.Error("نفّذ التفريغ النصي أولاً لتحليل المحاضرة واستخراج المهام والفهرس.")
        }
        val sys = "أنت محلل محاضرات ومقابلات باللغة العربية. " +
            "لا تنسب الكلام أبداً لأي اسم شخص حقيقي ما لم يرد صراحة وبثقة في النص، واكتفِ بتسميات تقريبية مثل «متحدث 1» و«متحدث 2». " +
            "استخرج الموضوعات، والأسئلة والأجوبة الواردة في المحتوى، والمهام المطلوبة، وفهرس المحاضرة الزمني."
        val primary = buildModel(IntelligenceCapabilityDisclosure.PRIMARY_MODEL, lectureSchema, ThinkingLevel.LOW, sys)
        val fallback = buildModel(IntelligenceCapabilityDisclosure.FALLBACK_MODEL, lectureSchema, ThinkingLevel.MINIMAL, sys)

        val prompt = content {
            text("حلّل المحاضرة / الحوار التالي للمذاكرة والمراجعة:\n\n$contextBlock")
        }
        return when (val res = executeStructured(primary, fallback, prompt)) {
            is AppResult.Success -> AppResult.Success(parseLectureJson(res.data.first, res.data.second))
            is AppResult.Error -> res
        }
    }

    suspend fun generateStudyKit(
        videoUri: String,
        videoTitle: String,
        transcriptSegments: List<TranscriptSegment>,
        ocrHits: List<OcrFrameHit>
    ): AppResult<GeneratedStudyKitResult> {
        val contextBlock = buildGroundedContext(videoTitle, transcriptSegments, ocrHits)
        if (contextBlock.isBlank()) {
            return AppResult.Error("قم بتفريغ الفيديو أو استخراج نصوص الشاشة أولاً لتوليد أسئلة المراجعة والبطاقات.")
        }
        val sys = "أنت معلم خبير تبني أدوات مذاكرة (أسئلة اختيار من متعدد، بطاقات تعليمية Flashcards، وأهم المفاهيم) بالاعتماد الحصري على محتوى الفيديو."
        val primary = buildModel(IntelligenceCapabilityDisclosure.PRIMARY_MODEL, studyKitSchema, ThinkingLevel.LOW, sys)
        val fallback = buildModel(IntelligenceCapabilityDisclosure.FALLBACK_MODEL, studyKitSchema, ThinkingLevel.MINIMAL, sys)

        val prompt = content {
            text("أنشئ 4 أسئلة مراجعة و5 بطاقات تعليمية و5 مفاهيم أساسية مع ربطها بالطوابع الزمنية من المحتوى التالي:\n\n$contextBlock")
        }
        return when (val res = executeStructured(primary, fallback, prompt)) {
            is AppResult.Success -> AppResult.Success(parseStudyKitJson(videoUri, res.data.first))
            is AppResult.Error -> res
        }
    }

    /**
     * Optional Gemini Cloud TTS (single-speaker WAV output, neutral standard voice — never clones a real voice).
     * Note: TTS models do not support systemInstruction or thinkingConfig.
     */
    @OptIn(PublicPreviewAPI::class)
    suspend fun synthesizeSpeechCloudTts(
        text: String,
        bcp47Language: String = "ar-SA",
        voiceName: String = "Kore"
    ): AppResult<ByteArray> {
        val clean = text.trim()
        if (clean.isBlank()) return AppResult.Error("النص فارغ.")

        suspend fun runTts(modelName: String): ByteArray? {
            val config = generationConfig {
                responseModalities = listOf(ResponseModality.AUDIO)
                speechConfig = SpeechConfig(
                    voice = Voice(voiceName),
                    languageCode = bcp47Language
                )
            }
            val model = Firebase.ai.generativeModel(
                modelName = modelName,
                generationConfig = config
            )
            val prompt = content {
                text(
                    text = clean,
                    speechMetadata = SpeechMetadata(style = "clear, neutral, studio dubbing narrator")
                )
            }
            val response = withTimeout(30_000L) { model.generateContent(prompt) }
            val inlinePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<InlineDataPart>()
                ?.firstOrNull()
            return inlinePart?.inlineData
        }

        return try {
            val wav = runTts(IntelligenceCapabilityDisclosure.CLOUD_TTS_MODEL)
                ?: runTts(IntelligenceCapabilityDisclosure.CLOUD_TTS_PRO_MODEL)
            if (wav != null && wav.size > 44) AppResult.Success(wav)
            else AppResult.Error("لم يرجع محرك Gemini TTS بيانات صوتية صالحة. يمكنك استخدام Android TTS المحلي.")
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            AppResult.Error(
                "تعذر التوليد عبر Gemini TTS (${mapAiError(e)}). بديل مجاني متاح: اختر محرك Android TTS المحلي.",
                e
            )
        }
    }

    private fun buildGroundedContext(
        title: String,
        transcriptSegments: List<TranscriptSegment>,
        ocrHits: List<OcrFrameHit>
    ): String {
        if (transcriptSegments.isEmpty() && ocrHits.isEmpty()) return ""
        return buildString {
            append("عنوان الفيديو: ").append(title).append('\n')
            if (transcriptSegments.isNotEmpty()) {
                append("\n--- التفريغ الصوتي ---\n")
                transcriptSegments.take(240).forEach { seg ->
                    append("[")
                    append(Formatters.formatDurationMs(seg.startMs))
                    append(" | ").append(seg.startMs).append("ms")
                    seg.speakerLabel?.takeIf { it.isNotBlank() }?.let { append(" | ").append(it) }
                    append("] ").append(seg.text).append('\n')
                }
            }
            if (ocrHits.isNotEmpty()) {
                append("\n--- النصوص الظاهرة على الشاشة (OCR) ---\n")
                ocrHits.take(120).forEach { hit ->
                    append("[")
                    append(Formatters.formatDurationMs(hit.timestampMs))
                    append(" | ").append(hit.timestampMs).append("ms | ").append(hit.category.labelAr)
                    append("] ").append(hit.detectedText).append('\n')
                }
            }
        }.trim()
    }

    private fun mapAiError(e: Exception): String = when (e) {
        is TimeoutCancellationException, is RequestTimeoutException ->
            "انتهت مهلة الاتصال بالخادم الذكي. حاول بمقطع أقصر أو تحقق من الشبكة."
        is QuotaExceededException ->
            "تم تجاوز حصة Gemini أو أن الميزة تتطلب خطة Firebase Blaze المفعّلة."
        is ServerException ->
            "خدمة الذكاء الاصطناعي غير متاحة مؤقتاً أو تتطلب خطة Firebase Blaze. يمكنك استخدام المحركات المحلية."
        else -> {
            val detail = e.localizedMessage?.take(140) ?: e.javaClass.simpleName
            "تعذر إتمام الطلب الذكي: $detail"
        }
    }

    companion object {
        private const val TAG = "SpeechVideoIntelAi"

        fun extractJsonObject(raw: String): JSONObject? {
            val start = raw.indexOf('{')
            val end = raw.lastIndexOf('}')
            if (start < 0 || end <= start) return null
            return runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull()
        }

        fun parseTranscriptJson(
            raw: String,
            offsetMs: Long = 0L
        ): Pair<List<TranscriptSegment>, List<String>> {
            val obj = extractJsonObject(raw) ?: return emptyList<TranscriptSegment>() to emptyList()
            val langs = mutableListOf<String>()
            val langArr = obj.optJSONArray("detectedLanguages")
            if (langArr != null) {
                for (i in 0 until langArr.length()) {
                    langArr.optString(i).trim().takeIf { it.isNotBlank() }?.let { langs.add(it) }
                }
            }
            val arr = obj.optJSONArray("segments") ?: return emptyList<TranscriptSegment>() to langs.distinct()
            val out = mutableListOf<TranscriptSegment>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val text = item.optString("text").trim()
                if (text.isBlank()) continue
                val start = (item.optLong("startMs", 0L).coerceAtLeast(0L) + offsetMs)
                val rawEnd = (item.optLong("endMs", 0L).coerceAtLeast(0L) + offsetMs)
                val end = rawEnd.coerceAtLeast(start + 450L)
                val lang = item.optString("languageCode", "ar").ifBlank { "ar" }
                val rawSpeaker = if (item.isNull("speakerLabel")) null else item.optString("speakerLabel").trim().takeIf { it.isNotBlank() }
                val safeSpeaker = sanitizeSpeakerLabel(rawSpeaker, out.size)
                out.add(
                    TranscriptSegment(
                        id = UUID.randomUUID().toString(),
                        index = out.size + 1,
                        startMs = start,
                        endMs = end,
                        text = text,
                        languageCode = lang,
                        speakerLabel = safeSpeaker
                    )
                )
            }
            return out to langs.distinct()
        }

        /**
         * Ensures speaker labels remain generic/approximate and never expose guessed real names.
         */
        fun sanitizeSpeakerLabel(raw: String?, fallbackIdx: Int): String? {
            if (raw.isNullOrBlank()) return null
            val trimmed = raw.trim()
            val allowedGeneric = trimmed.startsWith("متحدث") ||
                trimmed.startsWith("المتحدث") ||
                trimmed.startsWith("محاضر") ||
                trimmed.startsWith("سائل") ||
                trimmed.startsWith("Speaker", ignoreCase = true)
            return if (allowedGeneric) trimmed else "متحدث ${(fallbackIdx % 4) + 1} (تقريبي)"
        }

        fun splitTranscriptIntoSentences(segments: List<TranscriptSegment>): List<TranscriptSegment> {
            val result = mutableListOf<TranscriptSegment>()
            val splitRegex = Regex("""(?<=[.!؟?!\n])\s+""")
            for (seg in segments) {
                val parts = seg.text.split(splitRegex).map { it.trim() }.filter { it.isNotBlank() }
                if (parts.size <= 1) {
                    result.add(seg.copy(index = result.size + 1))
                } else {
                    val totalChars = parts.sumOf { it.length }.coerceAtLeast(1)
                    var cursorMs = seg.startMs
                    val totalDur = seg.durationMs
                    parts.forEachIndexed { idx, part ->
                        val frac = part.length.toDouble() / totalChars.toDouble()
                        val dur = if (idx == parts.lastIndex) {
                            (seg.endMs - cursorMs).coerceAtLeast(350L)
                        } else {
                            (totalDur * frac).toLong().coerceAtLeast(350L)
                        }
                        val nextEnd = (cursorMs + dur).coerceAtMost(seg.endMs.coerceAtLeast(cursorMs + 350L))
                        result.add(
                            seg.copy(
                                id = UUID.randomUUID().toString(),
                                index = result.size + 1,
                                startMs = cursorMs,
                                endMs = nextEnd,
                                text = part,
                                translatedText = ""
                            )
                        )
                        cursorMs = nextEnd
                    }
                }
            }
            return result
        }

        fun parseOcrJson(
            raw: String,
            thumbByTs: Map<Long, String?> = emptyMap()
        ): List<OcrFrameHit> {
            val obj = extractJsonObject(raw) ?: return emptyList()
            val arr = obj.optJSONArray("hits") ?: return emptyList()
            val hits = mutableListOf<OcrFrameHit>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val txt = item.optString("detectedText").trim()
                if (txt.isBlank()) continue
                val ts = item.optLong("timestampMs", 0L).coerceAtLeast(0L)
                val catName = item.optString("category", OcrCategory.OTHER.name)
                val cat = runCatching { OcrCategory.valueOf(catName) }.getOrDefault(OcrCategory.OTHER)
                val nearestThumb = thumbByTs.entries.minByOrNull { kotlin.math.abs(it.key - ts) }?.value
                hits.add(
                    OcrFrameHit(
                        id = UUID.randomUUID().toString(),
                        timestampMs = ts,
                        detectedText = txt,
                        category = cat,
                        thumbnailPath = nearestThumb
                    )
                )
            }
            return hits.sortedBy { it.timestampMs }
        }

        fun parseTranslationsJson(raw: String): Map<String, String> {
            val obj = extractJsonObject(raw) ?: return emptyMap()
            val arr = obj.optJSONArray("items") ?: return emptyMap()
            val out = linkedMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val id = item.optString("id").trim()
                val text = item.optString("translatedText").trim()
                if (id.isNotBlank() && text.isNotBlank()) out[id] = text
            }
            return out
        }

        fun parseSummaryJson(raw: String, modelUsed: String = ""): VideoSummaryResult {
            val obj = extractJsonObject(raw) ?: return VideoSummaryResult(
                shortSummary = raw.trim().take(240),
                detailedSummary = raw.trim(),
                modelUsed = modelUsed
            )
            return VideoSummaryResult(
                shortSummary = obj.optString("shortSummary").trim(),
                detailedSummary = obj.optString("detailedSummary").trim(),
                keyPoints = readStringList(obj.optJSONArray("keyPoints")),
                chapters = readChapterList(obj.optJSONArray("chapters")),
                mainHeadings = readStringList(obj.optJSONArray("mainHeadings")),
                keywords = readStringList(obj.optJSONArray("keywords")),
                importantTimestamps = readChapterList(obj.optJSONArray("importantTimestamps")),
                modelUsed = modelUsed
            )
        }

        fun parseQaJson(question: String, raw: String, modelUsed: String = ""): VideoQaAnswer {
            val obj = extractJsonObject(raw) ?: return VideoQaAnswer(
                id = UUID.randomUUID().toString(),
                question = question,
                answer = raw.trim(),
                groundedInContent = false,
                insufficientContextNote = "تعذر تحليل الإجابة المنظمة.",
                modelUsed = modelUsed
            )
            val grounded = obj.optBoolean("groundedInContent", true)
            val timestamps = mutableListOf<Long>()
            val tsArr = obj.optJSONArray("supportingTimestampsMs")
            if (tsArr != null) {
                for (i in 0 until tsArr.length()) {
                    val v = tsArr.optLong(i, -1L)
                    if (v >= 0L) timestamps.add(v)
                }
            }
            val note = if (obj.isNull("insufficientContextNote")) null else obj.optString("insufficientContextNote").trim().takeIf { it.isNotBlank() }
            return VideoQaAnswer(
                id = UUID.randomUUID().toString(),
                question = question,
                answer = obj.optString("answer").trim(),
                supportingTimestampsMs = if (grounded) timestamps.distinct().sorted() else emptyList(),
                groundedInContent = grounded,
                insufficientContextNote = note,
                modelUsed = modelUsed
            )
        }

        fun parseLectureJson(raw: String, modelUsed: String = ""): SpeakerLectureReport {
            val obj = extractJsonObject(raw) ?: return SpeakerLectureReport(
                speakerModeDisclosure = "تمييز المتحدثين تقريبي ولا ينسب أي كلام لشخص حقيقي.",
                modelUsed = modelUsed
            )
            val qaList = mutableListOf<LectureQaItem>()
            val qaArr = obj.optJSONArray("qaItems")
            if (qaArr != null) {
                for (i in 0 until qaArr.length()) {
                    val item = qaArr.optJSONObject(i) ?: continue
                    val q = item.optString("question").trim()
                    val a = item.optString("answer").trim()
                    if (q.isNotBlank() || a.isNotBlank()) {
                        qaList.add(
                            LectureQaItem(
                                id = UUID.randomUUID().toString(),
                                question = q,
                                answer = a,
                                timestampMs = item.optLong("timestampMs", 0L).coerceAtLeast(0L)
                            )
                        )
                    }
                }
            }
            return SpeakerLectureReport(
                speakerModeDisclosure = obj.optString("speakerModeDisclosure")
                    .ifBlank { "التسميات المستخدمة تقريبية ولا تعبّر عن هوية شخصية حقيقية." },
                topics = readStringList(obj.optJSONArray("topics")),
                qaItems = qaList,
                actionItems = readStringList(obj.optJSONArray("actionItems")),
                timelineIndex = readChapterList(obj.optJSONArray("timelineIndex")),
                modelUsed = modelUsed
            )
        }

        fun parseStudyKitJson(videoUri: String, raw: String): GeneratedStudyKitResult {
            val obj = extractJsonObject(raw)
                ?: return GeneratedStudyKitResult(emptyList(), emptyList(), emptyList())
            val questions = mutableListOf<StudyQuizQuestion>()
            val qArr = obj.optJSONArray("quizQuestions")
            if (qArr != null) {
                for (i in 0 until qArr.length()) {
                    val item = qArr.optJSONObject(i) ?: continue
                    val qText = item.optString("question").trim()
                    val opts = readStringList(item.optJSONArray("options"))
                    if (qText.isNotBlank() && opts.size >= 2) {
                        val correct = item.optInt("correctIndex", 0).coerceIn(0, opts.lastIndex)
                        val ts = if (item.isNull("timestampMs")) null else item.optLong("timestampMs", -1L).takeIf { it >= 0L }
                        questions.add(
                            StudyQuizQuestion(
                                id = UUID.randomUUID().toString(),
                                question = qText,
                                options = opts,
                                correctIndex = correct,
                                explanation = item.optString("explanation").trim(),
                                timestampMs = ts
                            )
                        )
                    }
                }
            }
            val cards = mutableListOf<StudyFlashcard>()
            val cArr = obj.optJSONArray("flashcards")
            if (cArr != null) {
                for (i in 0 until cArr.length()) {
                    val item = cArr.optJSONObject(i) ?: continue
                    val front = item.optString("frontPrompt").trim()
                    val back = item.optString("backAnswer").trim()
                    if (front.isNotBlank() && back.isNotBlank()) {
                        val ts = if (item.isNull("timestampMs")) null else item.optLong("timestampMs", -1L).takeIf { it >= 0L }
                        cards.add(
                            StudyFlashcard(
                                id = UUID.randomUUID().toString(),
                                videoUri = videoUri,
                                frontPrompt = front,
                                backAnswer = back,
                                timestampMs = ts
                            )
                        )
                    }
                }
            }
            val concepts = mutableListOf<StudyConcept>()
            val kArr = obj.optJSONArray("concepts")
            if (kArr != null) {
                for (i in 0 until kArr.length()) {
                    val item = kArr.optJSONObject(i) ?: continue
                    val term = item.optString("term").trim()
                    val sum = item.optString("summary").trim()
                    if (term.isNotBlank() && sum.isNotBlank()) {
                        val ts = if (item.isNull("timestampMs")) null else item.optLong("timestampMs", -1L).takeIf { it >= 0L }
                        concepts.add(
                            StudyConcept(
                                id = UUID.randomUUID().toString(),
                                videoUri = videoUri,
                                term = term,
                                summary = sum,
                                timestampMs = ts
                            )
                        )
                    }
                }
            }
            return GeneratedStudyKitResult(questions, cards, concepts)
        }

        private fun readStringList(arr: JSONArray?): List<String> {
            if (arr == null) return emptyList()
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                arr.optString(i).trim().takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            return out
        }

        private fun readChapterList(arr: JSONArray?): List<VideoChapterMarker> {
            if (arr == null) return emptyList()
            val out = mutableListOf<VideoChapterMarker>()
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                if (title.isBlank()) continue
                out.add(
                    VideoChapterMarker(
                        id = UUID.randomUUID().toString(),
                        timestampMs = item.optLong("timestampMs", 0L).coerceAtLeast(0L),
                        title = title,
                        summary = item.optString("summary").trim()
                    )
                )
            }
            return out.sortedBy { it.timestampMs }
        }
    }
}
