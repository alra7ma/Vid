package com.vidiohatak.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerationConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AiDirectorPlan
import com.vidiohatak.domain.AutoVideoStyle
import com.vidiohatak.domain.CreatorAudioAsset
import com.vidiohatak.domain.CreatorMediaAsset
import com.vidiohatak.domain.DirectorSceneDecision
import com.vidiohatak.domain.DocumentaryChapter
import com.vidiohatak.domain.GeneratedSceneDraft
import com.vidiohatak.domain.VideoTransitionType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.util.UUID

/**
 * Structured Firebase AI Logic (Gemini) service powering:
 * - AI Video Director (natural prompt -> editable scene plan, transitions, music choice, titles)
 * - Script & Multi-Scene Storyboard Generator
 * - Documentary chapter planner strictly grounded in user-provided notes (never invents facts)
 * - Optional cloud frame generation (gemini-nano-banana-2.1) with explicit user consent
 */
class AiVideoDirectorService {

    private val directorSchema = Schema.obj(
        properties = mapOf(
            "style" to Schema.enumeration(AutoVideoStyle.entries.map { it.name }, "Video visual style"),
            "targetDurationSec" to Schema.integer("Total target video duration in seconds"),
            "recommendedMusicIndex" to Schema.integer("Zero-based index of chosen music track, or -1 if none", nullable = true),
            "introTitle" to Schema.string("Arabic intro headline"),
            "outroTitle" to Schema.string("Arabic outro message"),
            "rationaleAr" to Schema.string("Brief Arabic explanation of directing decisions"),
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "mediaIndex" to Schema.integer("Zero-based index from user's selected media"),
                        "suggestedTitle" to Schema.string("Short Arabic overlay title for this scene"),
                        "durationMs" to Schema.integer("Scene duration in milliseconds (1500..12000)"),
                        "transition" to Schema.enumeration(VideoTransitionType.entries.map { it.name }, "Transition type"),
                        "noteAr" to Schema.string("Short directing note in Arabic")
                    ),
                    optionalProperties = listOf("noteAr")
                ),
                description = "Ordered scenes using user's selected media items"
            )
        ),
        optionalProperties = listOf("recommendedMusicIndex", "rationaleAr")
    )

    private val multiSceneSchema = Schema.obj(
        properties = mapOf(
            "scenes" to Schema.array(
                items = Schema.obj(
                    properties = mapOf(
                        "sceneNumber" to Schema.integer("1-based scene number"),
                        "title" to Schema.string("Arabic scene title"),
                        "narration" to Schema.string("Arabic voiceover/script line"),
                        "visualCue" to Schema.string("Visual composition description"),
                        "durationSec" to Schema.integer("Duration in seconds (2..15)")
                    )
                ),
                description = "Ordered video scenes"
            )
        )
    )

    private fun structuredConfig(schema: Schema, level: ThinkingLevel): GenerationConfig = generationConfig {
        responseMimeType = "application/json"
        responseSchema = schema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig { thinkingLevel = level }
    }

    private val primaryDirectorModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = structuredConfig(directorSchema, ThinkingLevel.LOW),
            systemInstruction = content {
                text(
                    "أنت مخرج فيديو محترف داخل تطبيق فيديوهاتك. " +
                        "مهمتك فهم وصف المستخدم واقتراح خطة مونتاج حقيقية تعتمد حصراً على الملفات والملفات الصوتية التي حددها المستخدم."
                )
            }
        )
    }

    private val fallbackDirectorModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = structuredConfig(directorSchema, ThinkingLevel.MINIMAL),
            systemInstruction = content {
                text("أنت مخرج فيديو محترف داخل تطبيق فيديوهاتك. استخدم ملفات المستخدم فقط.")
            }
        )
    }

    private val primarySceneModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = structuredConfig(multiSceneSchema, ThinkingLevel.LOW),
            systemInstruction = content {
                text(
                    "أنت كاتب سيناريو ومخرج عربي محترف. التزم بالحقيقة ولا تختلق أي وقائع تاريخية أو بيانات غير مذكورة في مدخلات المستخدم."
                )
            }
        )
    }

    private val fallbackSceneModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = structuredConfig(multiSceneSchema, ThinkingLevel.MINIMAL),
            systemInstruction = content {
                text("أنت كاتب سيناريو ومخرج عربي محترف. لا تختلق أي وقائع تاريخية من خارج مدخلات المستخدم.")
            }
        )
    }

    private val cloudImageGenModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    suspend fun createDirectorPlan(
        userPrompt: String,
        mediaItems: List<CreatorMediaAsset>,
        licensedMusicList: List<CreatorAudioAsset>
    ): AppResult<AiDirectorPlan> {
        val cleanPrompt = userPrompt.trim()
        if (cleanPrompt.isBlank()) {
            return AppResult.Error("يرجى كتابة وصف الفيديو المطلوب أولاً.")
        }
        if (mediaItems.isEmpty()) {
            return AppResult.Error("اختر صورة أو فيديو واحداً على الأقل ليقوم المخرج الذكي بترتيبها.")
        }

        val mediaListing = mediaItems.mapIndexed { idx, item ->
            val kind = if (item.isImage) "صورة" else "فيديو (${item.sourceDurationMs / 1000}ث)"
            "[$idx] ${item.title} — $kind"
        }.joinToString("\n")

        val musicListing = if (licensedMusicList.isEmpty()) {
            "لا توجد مقاطع موسيقية مضافة من المستخدم."
        } else {
            licensedMusicList.mapIndexed { idx, m -> "[$idx] ${m.title} (${m.durationMs / 1000}ث)" }.joinToString("\n")
        }

        val promptText = """
            طلب المستخدم:
            "$cleanPrompt"

            الملفات التي حددها المستخدم (استخدم فهارسها 0..${mediaItems.lastIndex} فقط):
            $mediaListing

            الموسيقى المرخصة التي وفرها المستخدم:
            $musicListing

            أنشئ خطة إخراج متكاملة بالعربية تشمل الأسلوب، المدة الإجمالية بالثواني، ترتيب المشاهد مع عناوين قصيرة مناسبة، الانتقالات، واختيار الموسيقى المناسبة من القائمة أعلاه إن وُجدت.
        """.trimIndent()

        return try {
            val rawJson = streamStructuredWithFallback(primaryDirectorModel, fallbackDirectorModel, promptText)
            if (rawJson.isBlank()) return AppResult.Error("لم يُرجع المخرج الذكي خطة صالحة.")
            val plan = parseDirectorPlanJson(rawJson, cleanPrompt, mediaItems, licensedMusicList)
            AppResult.Success(plan)
        } catch (e: TimeoutCancellationException) {
            AppResult.Error("انتهت مهلة تحليل المخرج الذكي. حاول مجدداً.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Director planning failed", e)
            AppResult.Error(e.localizedMessage ?: "تعذر إنشاء خطة المخرج الذكي.")
        }
    }

    suspend fun generateScriptAndScenes(
        topicPrompt: String,
        targetScenesCount: Int = 5,
        strictUserFactsOnly: Boolean = false
    ): AppResult<List<GeneratedSceneDraft>> {
        val clean = topicPrompt.trim()
        if (clean.isBlank()) return AppResult.Error("أدخل فكرة أو موضوع السيناريو أولاً.")

        val count = targetScenesCount.coerceIn(2, 10)
        val constraint = if (strictUserFactsOnly) {
            "تنبيه حاسم: التزم حصراً بالحقائق والمعلومات المذكورة في النص التالي ولا تختلق أي تواريخ أو وقائع تاريخية أو أسماء غير موجودة فيه."
        } else {
            "اكتب سيناريو واضحاً ومترابطاً بالعربية."
        }

        val fullPrompt = """
            $constraint
            المطلوب تقسيم المحتوى إلى $count مشاهد متسلسلة للفيديو بناءً على النص التالي:
            "$clean"
        """.trimIndent()

        return try {
            val rawJson = streamStructuredWithFallback(primarySceneModel, fallbackSceneModel, fullPrompt)
            if (rawJson.isBlank()) return AppResult.Error("لم يرجع نموذج السيناريو استجابة صالحة.")
            val scenes = parseScenesJson(rawJson)
            if (scenes.isEmpty()) AppResult.Error("تعذر استخراج المشاهد من استجابة النموذج.")
            else AppResult.Success(scenes)
        } catch (e: TimeoutCancellationException) {
            AppResult.Error("انتهت مهلة توليد السيناريو.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Scene generation failed", e)
            AppResult.Error(e.localizedMessage ?: "تعذر توليد السيناريو والمشاهد.")
        }
    }

    suspend fun generateDocumentaryChaptersFromNotes(
        userNotes: String,
        chaptersCount: Int
    ): AppResult<List<DocumentaryChapter>> {
        if (userNotes.trim().length < 12) {
            return AppResult.Error("أدخل ملاحظات أو حقائق المشروع أولاً (لا يختلق التطبيق وقائع تاريخية من فراغ).")
        }
        return when (val res = generateScriptAndScenes(userNotes, chaptersCount.coerceIn(2, 8), strictUserFactsOnly = true)) {
            is AppResult.Error -> res
            is AppResult.Success -> {
                val chapters = res.data.map { draft ->
                    DocumentaryChapter(
                        id = UUID.randomUUID().toString(),
                        chapterTitle = draft.title,
                        narrationScript = draft.narration,
                        durationSec = draft.durationSec.coerceIn(3, 20)
                    )
                }
                AppResult.Success(chapters)
            }
        }
    }

    suspend fun generateOptionalCloudSceneFrame(
        sceneDescription: String,
        referenceBitmap: Bitmap? = null
    ): AppResult<Bitmap> {
        val clean = sceneDescription.trim()
        if (clean.isBlank()) return AppResult.Error("أدخل وصف المشهد قبل التوليد.")
        return try {
            val response = withTimeout(55_000L) {
                cloudImageGenModel.generateContent(
                    content {
                        if (referenceBitmap != null) image(referenceBitmap)
                        text("أنشئ مشهداً بصرياً احترافياً عالي الجودة يناسب الفيديو التالي: $clean")
                    }
                )
            }
            val bmp = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()?.image
            if (bmp != null) AppResult.Success(bmp)
            else AppResult.Error("لم يُرجع النموذج السحابي إطار صورة (يتطلب تفعيل خطة Blaze السحابية).")
        } catch (e: TimeoutCancellationException) {
            AppResult.Error("انتهت مهلة توليد الإطار السحابي.")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Cloud frame generation failed", e)
            AppResult.Error(e.localizedMessage ?: "تعذر توليد الإطار السحابي (تحقق من خطة Blaze والاتصال).")
        }
    }

    private suspend fun streamStructuredWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        prompt: String
    ): String {
        try {
            return withTimeout(25_000L) {
                val sb = StringBuilder()
                primary.generateContentStream(prompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString()
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary structured AI model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Transient AI error; falling back", e)
        }
        return withTimeout(35_000L) {
            val sb = StringBuilder()
            fallback.generateContentStream(prompt).collect { chunk ->
                chunk.text?.let { sb.append(it) }
            }
            sb.toString()
        }
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || Regex("\\b(?:400|401|403)\\b").containsMatchIn(msg)) return false
            return Regex("\\b(?:429|503|504)\\b").containsMatchIn(msg) ||
                listOf("unavailable", "overloaded", "quota", "rate limit", "deadline exceeded").any { it in msg }
        }
        return false
    }

    companion object {
        private const val TAG = "AiVideoDirectorService"

        fun parseDirectorPlanJson(
            rawJson: String,
            originalPrompt: String,
            mediaItems: List<CreatorMediaAsset>,
            musicList: List<CreatorAudioAsset>
        ): AiDirectorPlan {
            val obj = JSONObject(rawJson)
            val style = runCatching { AutoVideoStyle.valueOf(obj.optString("style")) }
                .getOrDefault(AutoVideoStyle.CINEMATIC)
            val targetSec = obj.optInt("targetDurationSec", 45).coerceIn(10, 600)
            val musicIdx = if (obj.isNull("recommendedMusicIndex")) -1 else obj.optInt("recommendedMusicIndex", -1)
            val validMusicIdx = musicIdx.takeIf { it in musicList.indices }
            val musicTitle = validMusicIdx?.let { musicList[it].title } ?: ""

            val arr = obj.optJSONArray("scenes")
            val parsedScenes = mutableListOf<DirectorSceneDecision>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val s = arr.getJSONObject(i)
                    val mIdx = s.optInt("mediaIndex", i % mediaItems.size).coerceIn(0, mediaItems.lastIndex)
                    val media = mediaItems[mIdx]
                    val tr = runCatching { VideoTransitionType.valueOf(s.optString("transition")) }
                        .getOrDefault(style.defaultTransition)
                    val dur = s.optLong("durationMs", style.recommendedClipMs).coerceIn(1200L, 15_000L)
                    parsedScenes.add(
                        DirectorSceneDecision(
                            mediaIndex = mIdx,
                            mediaTitle = media.title,
                            suggestedTitle = s.optString("suggestedTitle", media.title),
                            suggestedDurationMs = dur,
                            transition = tr,
                            noteAr = s.optString("noteAr", "")
                        )
                    )
                }
            }
            if (parsedScenes.isEmpty()) {
                val perItemMs = ((targetSec * 1000L) / mediaItems.size.coerceAtLeast(1)).coerceIn(1500L, 8000L)
                mediaItems.forEachIndexed { idx, item ->
                    parsedScenes.add(
                        DirectorSceneDecision(
                            mediaIndex = idx,
                            mediaTitle = item.title,
                            suggestedTitle = item.title,
                            suggestedDurationMs = perItemMs,
                            transition = style.defaultTransition
                        )
                    )
                }
            }
            return AiDirectorPlan(
                prompt = originalPrompt,
                style = style,
                targetTotalDurationSec = targetSec,
                recommendedMusicIndex = validMusicIdx,
                recommendedMusicTitle = musicTitle,
                introTitle = obj.optString("introTitle", "قصة بصرية"),
                outroTitle = obj.optString("outroTitle", "شكراً للمشاهدة"),
                rationaleAr = obj.optString("rationaleAr", ""),
                scenes = parsedScenes,
                approvedByUser = false
            )
        }

        fun parseScenesJson(rawJson: String): List<GeneratedSceneDraft> {
            val obj = JSONObject(rawJson)
            val arr = obj.optJSONArray("scenes") ?: return emptyList()
            val out = mutableListOf<GeneratedSceneDraft>()
            for (i in 0 until arr.length()) {
                val s = arr.getJSONObject(i)
                out.add(
                    GeneratedSceneDraft(
                        id = UUID.randomUUID().toString(),
                        sceneNumber = s.optInt("sceneNumber", i + 1),
                        title = s.optString("title", "مشهد ${i + 1}"),
                        narration = s.optString("narration", ""),
                        visualCue = s.optString("visualCue", ""),
                        durationSec = s.optInt("durationSec", 4).coerceIn(2, 20)
                    )
                )
            }
            return out
        }
    }
}
