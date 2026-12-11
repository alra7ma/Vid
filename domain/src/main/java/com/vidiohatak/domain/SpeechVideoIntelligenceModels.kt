package com.vidiohatak.domain

enum class IntelligenceStudioTab(val labelAr: String, val subtitleAr: String) {
    SPEECH_TO_TEXT("1. التفريغ النصي", "تحويل الكلام إلى نص + SRT / VTT"),
    CONTENT_SEARCH("2. البحث في الفيديو", "بحث بالكلام وOCR والطابع الزمني"),
    OCR_SEARCH("3. نص الشاشة OCR", "استخراج نصوص الشرائح والعناوين واللافتات"),
    SUMMARIZER("4. تلخيص الفيديو", "ملخص قصير ومفصل وفصول وكلمات مفتاحية"),
    ASK_VIDEO("5. اسأل عن الفيديو", "إجابات موثّقة بالطوابع الزمنية فقط"),
    AUTO_SUBTITLES("6. الترجمة التلقائية", "توقيت وتعديل وترجمة ودمج اختياري"),
    AI_DUBBING("7. الدبلجة الذكية", "تفريغ وترجمة ونطق ومزامنة بمسار أصلي مستقل"),
    SPEAKER_LECTURE("8. المتحدثين والمحاضرات", "نقاط وأسئلة ومهام وفهرس للمذاكرة"),
    STUDY_MODE("9. وضع المذاكرة", "سرعة وتكرار A-B وملاحظات وبطاقات واختبار")
}

enum class IntelligenceLanguageOption(
    val code: String,
    val labelAr: String,
    val bcp47Tag: String
) {
    AUTO("auto", "كشف تلقائي (متعدد اللغات)", "ar"),
    ARABIC("ar", "العربية", "ar-SA"),
    ENGLISH("en", "English (الإنجليزية)", "en-US"),
    FRENCH("fr", "الفرنسية (Français)", "fr-FR"),
    SPANISH("es", "الإسبانية (Español)", "es-ES"),
    GERMAN("de", "الألمانية (Deutsch)", "de-DE"),
    TURKISH("tr", "التركية (Türkçe)", "tr-TR"),
    URDU("ur", "الأردية (اردو)", "ur-PK")
}

data class TranscriptSegment(
    val id: String,
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val languageCode: String = "ar",
    val speakerLabel: String? = null,
    val translatedText: String = "",
    val confidenceNote: String = ""
) {
    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(200L)
}

enum class OcrCategory(val labelAr: String) {
    TITLE("عنوان"),
    SLIDE("شريحة عرض"),
    SIGN("لافتة"),
    SUBTITLE("ترجمة / نص مدمج"),
    EDUCATION("محتوى تعليمي"),
    OTHER("نص مرئي")
}

data class OcrFrameHit(
    val id: String,
    val timestampMs: Long,
    val detectedText: String,
    val category: OcrCategory = OcrCategory.OTHER,
    val thumbnailPath: String? = null,
    val caveatAr: String = "الاستخراج البصري OCR يعتمد على وضوح الإطار؛ قد يتأثر بالضبابية أو ضعف التباين أو الخطوط المزخرفة."
)

data class VideoIntelligenceIndex(
    val videoUri: String,
    val videoTitle: String,
    val durationMs: Long = 0L,
    val detectedLanguages: List<String> = emptyList(),
    val transcriptSegments: List<TranscriptSegment> = emptyList(),
    val ocrHits: List<OcrFrameHit> = emptyList(),
    val modelUsed: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
)

enum class VideoSearchMatchSource(val labelAr: String) {
    SPEECH("تفريغ الكلام"),
    OCR("النص على الشاشة (OCR)")
}

data class VideoSearchMatch(
    val id: String,
    val videoUri: String,
    val videoTitle: String,
    val source: VideoSearchMatchSource,
    val timestampMs: Long,
    val snippet: String,
    val matchedQuery: String,
    val thumbnailPath: String? = null
)

data class VideoChapterMarker(
    val id: String,
    val timestampMs: Long,
    val title: String,
    val summary: String = ""
)

data class VideoSummaryResult(
    val shortSummary: String,
    val detailedSummary: String,
    val keyPoints: List<String> = emptyList(),
    val chapters: List<VideoChapterMarker> = emptyList(),
    val mainHeadings: List<String> = emptyList(),
    val keywords: List<String> = emptyList(),
    val importantTimestamps: List<VideoChapterMarker> = emptyList(),
    val modelUsed: String = "",
    val generatedAtMs: Long = System.currentTimeMillis()
)

data class VideoQaAnswer(
    val id: String,
    val question: String,
    val answer: String,
    val supportingTimestampsMs: List<Long> = emptyList(),
    val groundedInContent: Boolean = true,
    val insufficientContextNote: String? = null,
    val modelUsed: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

enum class DubbingTtsEngine(val labelAr: String, val detailAr: String) {
    ANDROID_LOCAL_TTS(
        "محرك الجهاز المحلي (Android TTS)",
        "مجاني، يعمل دون خادم بمجرد تثبيت حزمة الصوت، ويستخدم صوتاً اصطناعياً قياسياً محايداً."
    ),
    GEMINI_CLOUD_TTS(
        "محرك Gemini TTS السحابي",
        "نطق طبيعي عبر Firebase AI Logic (gemini-3.8-flash-lite-tts)، يتطلب اتصالاً بالإنترنت وغالباً خطة Blaze مفعّلة."
    )
}

data class DubbingSegment(
    val id: String,
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val originalText: String,
    val translatedText: String,
    val ttsAudioPath: String? = null,
    val synthesizedDurationMs: Long = 0L,
    val statusNote: String = ""
)

data class DubbingProjectState(
    val sourceLanguage: IntelligenceLanguageOption = IntelligenceLanguageOption.AUTO,
    val targetLanguage: IntelligenceLanguageOption = IntelligenceLanguageOption.ARABIC,
    val ttsEngine: DubbingTtsEngine = DubbingTtsEngine.ANDROID_LOCAL_TTS,
    val geminiVoiceName: String = "Kore",
    val speechRate: Float = 1.0f,
    val originalAudioVolume: Float = 0.25f,
    val muteOriginalAudio: Boolean = false,
    val dubbedAudioVolume: Float = 1.0f,
    val segments: List<DubbingSegment> = emptyList(),
    val syncedDubAudioPath: String? = null,
    val exportedMp4Path: String? = null
)

data class LectureQaItem(
    val id: String,
    val question: String,
    val answer: String,
    val timestampMs: Long = 0L
)

data class SpeakerLectureReport(
    val speakerModeDisclosure: String,
    val topics: List<String> = emptyList(),
    val qaItems: List<LectureQaItem> = emptyList(),
    val actionItems: List<String> = emptyList(),
    val timelineIndex: List<VideoChapterMarker> = emptyList(),
    val modelUsed: String = "",
    val generatedAtMs: Long = System.currentTimeMillis()
)

data class StudyNote(
    val id: String,
    val videoUri: String,
    val timestampMs: Long,
    val noteText: String,
    val excerptText: String = "",
    val createdAtMs: Long = System.currentTimeMillis()
)

data class StudyQuizQuestion(
    val id: String,
    val question: String,
    val options: List<String>,
    val correctIndex: Int,
    val explanation: String,
    val timestampMs: Long? = null,
    val selectedOptionIndex: Int? = null
)

data class StudyFlashcard(
    val id: String,
    val videoUri: String,
    val frontPrompt: String,
    val backAnswer: String,
    val timestampMs: Long? = null,
    val mastered: Boolean = false
)

data class StudyConcept(
    val id: String,
    val videoUri: String,
    val term: String,
    val summary: String,
    val timestampMs: Long? = null,
    val savedAtMs: Long = System.currentTimeMillis()
)

data class VideoStudyBundle(
    val videoUri: String = "",
    val notes: List<StudyNote> = emptyList(),
    val quizQuestions: List<StudyQuizQuestion> = emptyList(),
    val flashcards: List<StudyFlashcard> = emptyList(),
    val concepts: List<StudyConcept> = emptyList()
)

object IntelligenceCapabilityDisclosure {
    const val PRIMARY_MODEL = "gemini-4-hydrogen"
    const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
    const val CLOUD_TTS_MODEL = "gemini-3.8-flash-lite-tts"
    const val CLOUD_TTS_PRO_MODEL = "gemini-3.8-flash-tts"

    val supportedLanguagesSummaryAr: String =
        "العربية، الإنجليزية، الفرنسية، الإسبانية، الألمانية، التركية، الأردية، ومعظم اللغات العالمية المدعومة في Gemini مع كشف تلقائي للغة."

    val pricingAndRequirementsAr: String =
        "• المعالجة المحلية (استخراج الصوت، تقسيم الجمل، تصدير TXT/SRT/VTT، فهرس البحث، سرعة التشغيل وتكرار A-B، دمج الفيديو والترجمة، وAndroid TTS): مجانية 100% على الجهاز دون رسوم.\n" +
            "• الميزات السحابية عبر Firebase AI Logic ($PRIMARY_MODEL و $FALLBACK_MODEL، واختيارياً $CLOUD_TTS_MODEL): تتطلب اتصالاً بالإنترنت وموافقة صريحة قبل إرسال المقطع الصوتي المضغوط أو إطارات OCR، وتخضع لحدود الحصة والتسعير في مشروع Firebase (قد تتطلب خطة Blaze وفق حصة الاستخدام وميزات TTS)."

    val accuracyAndEthicsLimitationsAr: String =
        "1. دقة OCR: استخراج النصوص من الشاشة يتأثر بوضوح الإطار وضغط الفيديو وسرعة الحركة والخطوط المزخرفة أو المكتوبة باليد، لذا يجب مراجعة النتيجة.\n" +
            "2. تمييز المتحدثين: التسمية في وضع المتحدثين والمحاضرات تقريبية («متحدث 1»، «متحدث 2») عند كشف تغيّر النبرة فقط، ولا ينسب التطبيق أي كلام لشخص حقيقي محدد بالاسم.\n" +
            "3. الإجابة عن الأسئلة: الأسئلة مقيدة بمحتوى التفريغ وOCR الموجودين فعلاً؛ عند عدم توفر المعلومة يصرّح التطبيق بعدم وجودها ولا يختلق حقائق.\n" +
            "4. الدبلجة: لا يقلّد التطبيق صوت أي شخص حقيقي دون موافقة، ويستخدم أصواتاً اصطناعية قياسية محايدة مع إبقاء المسار الأصلي مستقلاً."
}
