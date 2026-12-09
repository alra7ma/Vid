package com.vidiohatak.ai

import android.graphics.Bitmap
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.vidiohatak.core.AppResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

sealed interface AiStreamEvent {
    data object Loading : AiStreamEvent
    data class Streaming(val text: String) : AiStreamEvent
    data class Completed(val text: String, val usedDeepThinking: Boolean) : AiStreamEvent
    data class Error(val message: String) : AiStreamEvent
}

class VidiohatakAiService {

    private val systemPrompt = content {
        text(
            "أنت المساعد الهندسي والإبداعي المدمج في تطبيق «فيديوهاتك» (Vidiohatak ULTRA MAX). " +
                "أجب باللغة العربية الفصحى الواضحة والاحترافية مع تنظيم الإجابة بعناوين ونقاط عملية دقيقة. " +
                "تخصصك يشمل: تحليل روابط الوسائط، تخطيط مونتاج الفيديو والصوت، صياغة نصوص وترجمات SRT، " +
                "تحسين إعدادات الترميز MediaCodec، واقتراح خطط إنتاج احترافية."
        )
    }

    // Complex reasoning model: gemini-4-carbon with ThinkingLevel.HIGH and NO maxOutputTokens
    private val deepThinkingModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-carbon",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.HIGH
                }
            },
            systemInstruction = systemPrompt
        )
    }

    // Standard low-latency model: gemini-4-hydrogen with ThinkingLevel.LOW
    private val standardModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = systemPrompt
        )
    }

    // Fast fallback model for transient availability failures
    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = systemPrompt
        )
    }

    // Image editing / restoration / upscaling model (requires Firebase Blaze plan when enabled)
    private val imageEditModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-nano-banana-2.1",
            generationConfig = generationConfig {
                responseModalities = listOf(ResponseModality.IMAGE)
            }
        )
    }

    suspend fun editImageWithAi(
        inputBitmap: Bitmap,
        instruction: String
    ): AppResult<Bitmap> {
        return try {
            val response = withTimeout(60_000L) {
                imageEditModel.generateContent(
                    content {
                        image(inputBitmap)
                        text(instruction)
                    }
                )
            }
            val imagePart = response.candidates.firstOrNull()
                ?.content?.parts?.filterIsInstance<ImagePart>()
                ?.firstOrNull()
            val outBmp = imagePart?.image
            if (outBmp != null) {
                AppResult.Success(outBmp)
            } else {
                AppResult.Error("لم يُرجع نموذج الذكاء الاصطناعي صورة معدّلة.")
            }
        } catch (e: TimeoutCancellationException) {
            AppResult.Error("انتهت مهلة معالجة الصورة بالذكاء الاصطناعي (60 ثانية).")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "AI image edit failed", e)
            AppResult.Error(e.localizedMessage ?: "تعذر تنفيذ التعديل الذكي بالصورة (قد يتطلب تفعيل خطة Blaze السحابية).", e)
        }
    }

    fun streamPrompt(
        prompt: String,
        deepThinking: Boolean
    ): Flow<AiStreamEvent> = flow {
        val trimmed = prompt.trim()
        if (trimmed.isBlank()) {
            emit(AiStreamEvent.Error("يرجى كتابة سؤال أو وصف المهمة أولاً."))
            return@flow
        }

        emit(AiStreamEvent.Loading)
        val primary = if (deepThinking) deepThinkingModel else standardModel
        val primaryTimeoutMs = if (deepThinking) 45_000L else 25_000L

        try {
            val fullText = tryStreamWithTimeout(primary, primaryTimeoutMs, trimmed) { partial ->
                emit(AiStreamEvent.Streaming(partial))
            }
            if (fullText.isNotBlank()) {
                emit(AiStreamEvent.Completed(fullText, deepThinking))
            } else {
                emit(AiStreamEvent.Error("لم يُرجع النموذج استجابة نصية."))
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary AI model timed out; attempting fallback", e)
            runFallbackStream(trimmed, deepThinking) { event -> emit(event) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isTransientAiFailure(e)) {
                Log.w(TAG, "Transient AI error; attempting fallback", e)
                runFallbackStream(trimmed, deepThinking) { event -> emit(event) }
            } else {
                Log.e(TAG, "AI generation failed", e)
                emit(AiStreamEvent.Error(e.localizedMessage ?: "تعذر تنفيذ طلب الذكاء الاصطناعي."))
            }
        }
    }

    private suspend fun runFallbackStream(
        prompt: String,
        requestedDeepThinking: Boolean,
        emitEvent: suspend (AiStreamEvent) -> Unit
    ) {
        try {
            val fallbackText = tryStreamWithTimeout(fallbackModel, FALLBACK_TIMEOUT_MS, prompt) { partial ->
                emitEvent(AiStreamEvent.Streaming(partial))
            }
            if (fallbackText.isNotBlank()) {
                emitEvent(AiStreamEvent.Completed(fallbackText, requestedDeepThinking))
            } else {
                emitEvent(AiStreamEvent.Error("لم يُرجع النموذج الاحتياطي استجابة."))
            }
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Fallback AI model timed out", e)
            emitEvent(AiStreamEvent.Error("انتهت مهلة الاتصال بالنموذج. يرجى المحاولة مجدداً."))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Fallback AI generation failed", e)
            emitEvent(AiStreamEvent.Error(e.localizedMessage ?: "فشل الاتصال بخدمة الذكاء الاصطناعي."))
        }
    }

    private suspend fun tryStreamWithTimeout(
        model: GenerativeModel,
        timeoutMs: Long,
        prompt: String,
        onPartial: suspend (String) -> Unit
    ): String = withTimeout(timeoutMs) {
        val builder = StringBuilder()
        model.generateContentStream(prompt).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                builder.append(delta)
                onPartial(builder.toString())
            }
        }
        builder.toString()
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_REGEX.containsMatchIn(message) ||
                TRANSIENT_PHRASES.any { it in message }
        }
        return false
    }

    companion object {
        private const val TAG = "VidiohatakAiService"
        private const val FALLBACK_TIMEOUT_MS = 35_000L
        private val TRANSIENT_HTTP_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_PHRASES = listOf(
            "unavailable", "overloaded", "high demand", "resource exhausted",
            "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
        )
    }
}
