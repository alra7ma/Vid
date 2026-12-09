package com.vidiohatak.audioeditor

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.vidiohatak.core.AppResult
import com.vidiohatak.domain.AudioOutputFormat
import com.vidiohatak.domain.TtsVoiceInfo
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

class AndroidTtsSynthesizer(
    private val context: Context,
    private val storageManager: StorageWorkspaceManager,
    private val exporter: AudioFormatExporter
) {
    private var tts: TextToSpeech? = null
    private var cachedVoices: List<Voice> = emptyList()

    private val _isReady = MutableStateFlow(false)
    val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<TtsVoiceInfo>>(emptyList())
    val availableVoices: StateFlow<List<TtsVoiceInfo>> = _availableVoices.asStateFlow()

    private val _hasArabicVoice = MutableStateFlow(false)
    val hasArabicVoice: StateFlow<Boolean> = _hasArabicVoice.asStateFlow()

    private val _statusNote = MutableStateFlow("جارٍ تهيئة محرك تحويل النص إلى كلام...")
    val statusNote: StateFlow<String> = _statusNote.asStateFlow()

    fun initialize() {
        if (tts != null) return
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    runCatching { refreshVoices() }
                } else {
                    _isReady.value = false
                    _statusNote.value = "محرك النطق (TTS) غير متوفر أو غير مفعّل على هذا الجهاز."
                }
            }
        }.onFailure {
            _isReady.value = false
            _statusNote.value = "تعذر تشغيل محرك النطق على هذا الجهاز."
        }
    }

    private fun refreshVoices() {
        val engine = tts ?: return
        val rawVoices = runCatching { engine.voices?.toList().orEmpty() }.getOrDefault(emptyList())
        val filtered = rawVoices.filter { v ->
            val lang = v.locale.language.lowercase(Locale.US)
            lang == "ar" || lang == "en"
        }.sortedWith(compareByDescending<Voice> { it.locale.language == "ar" }.thenBy { it.name })

        cachedVoices = filtered
        val infos = filtered.map { v ->
            val isAr = v.locale.language.equals("ar", ignoreCase = true)
            val region = v.locale.country.takeIf { it.isNotBlank() } ?: ""
            val tag = if (region.isNotBlank()) "${v.locale.language}-$region" else v.locale.language
            TtsVoiceInfo(
                name = v.name,
                displayLabel = "${if (isAr) "العربية" else "English"} ($tag) • ${v.name.takeLast(14)}",
                languageTag = tag,
                isArabic = isAr,
                requiresNetwork = v.isNetworkConnectionRequired
            )
        }.toMutableList()

        val arabicAvailable = infos.any { it.isArabic } ||
            engine.isLanguageAvailable(Locale("ar")) >= TextToSpeech.LANG_AVAILABLE

        if (infos.isEmpty()) {
            if (engine.isLanguageAvailable(Locale("ar")) >= TextToSpeech.LANG_AVAILABLE) {
                infos.add(TtsVoiceInfo("LOCALE_AR", "العربية (الافتراضي)", "ar", true, false))
            }
            if (engine.isLanguageAvailable(Locale.US) >= TextToSpeech.LANG_AVAILABLE) {
                infos.add(TtsVoiceInfo("LOCALE_EN", "English (US Default)", "en-US", false, false))
            }
        }

        _availableVoices.value = infos
        _hasArabicVoice.value = arabicAvailable
        _isReady.value = infos.isNotEmpty()
        _statusNote.value = when {
            infos.isEmpty() -> "لا توجد حزم أصوات عربية أو إنجليزية مثبتة في محرك النطق على هذا الجهاز."
            !arabicAvailable -> "متاح الإنجليزية فقط؛ لتفعيل العربية يرجى تثبيت بيانات الصوت العربي في إعدادات TTS بالجهاز."
            else -> "تم تحميل ${infos.size} صوت جاهز (العربية والإنجليزية)."
        }
    }

    fun speakPreview(text: String, voiceName: String?, rate: Float, pitch: Float): AppResult<Unit> {
        val engine = tts ?: return AppResult.Error("محرك النطق غير جاهز بعد.")
        val cleanText = text.trim()
        if (cleanText.isBlank()) return AppResult.Error("اكتب النص المطلوب تحويله أولاً.")
        return try {
            val maxLen = runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(3900).coerceAtLeast(500)
            configureEngineVoice(engine, voiceName, rate, pitch)
            val res = engine.speak(cleanText.take(maxLen), TextToSpeech.QUEUE_FLUSH, null, "tts_preview_${System.currentTimeMillis()}")
            if (res == TextToSpeech.SUCCESS) AppResult.Success(Unit)
            else AppResult.Error("تعذر تشغيل المعاينة الصوتية.")
        } catch (t: Throwable) {
            AppResult.Error("تعذر تشغيل المعاينة الصوتية: ${t.localizedMessage ?: "خطأ"}", t)
        }
    }

    fun stopSpeaking() {
        runCatching { tts?.stop() }
    }

    suspend fun synthesizeToAudioFile(
        text: String,
        voiceName: String?,
        rate: Float,
        pitch: Float,
        outputFormat: AudioOutputFormat,
        outputPrefix: String = "tts_audio"
    ): AppResult<File> = withContext(Dispatchers.IO) {
        val engine = tts ?: return@withContext AppResult.Error("محرك النطق غير مهيأ.")
        val maxLen = runCatching { TextToSpeech.getMaxSpeechInputLength() }.getOrDefault(3900).coerceAtLeast(500)
        val cleanText = text.trim().take(maxLen)
        if (cleanText.isEmpty()) return@withContext AppResult.Error("أدخل النص المطلوب حفظه.")

        val tempWav = File(storageManager.tempDir, "tts_raw_${System.currentTimeMillis()}.wav")
        try {
            withContext(Dispatchers.Main) {
                configureEngineVoice(engine, voiceName, rate, pitch)
            }

            val utteranceId = UUID.randomUUID().toString()

            val synthOk = suspendCancellableCoroutine { cont ->
                cont.invokeOnCancellation { runCatching { engine.stop() } }
                runCatching {
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(id: String?) {}
                        override fun onDone(id: String?) {
                            if (id == utteranceId && cont.isActive) cont.resume(true)
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(id: String?) {
                            if (id == utteranceId && cont.isActive) cont.resume(false)
                        }

                        override fun onError(id: String?, errorCode: Int) {
                            if (id == utteranceId && cont.isActive) cont.resume(false)
                        }
                    })
                    val params = Bundle()
                    val queued = engine.synthesizeToFile(cleanText, params, tempWav, utteranceId)
                    if (queued != TextToSpeech.SUCCESS && cont.isActive) {
                        cont.resume(false)
                    }
                }.onFailure {
                    if (cont.isActive) cont.resume(false)
                }
            }

            if (!synthOk || !tempWav.exists() || tempWav.length() < 64L) {
                return@withContext AppResult.Error("فشل توليد الملف الصوتي من محرك TTS (تأكد من تنزيل حزمة الصوت المختار).")
            }

            if (outputFormat == AudioOutputFormat.WAV) {
                val finalWav = storageManager.createExportFile(outputPrefix, "wav")
                tempWav.copyTo(finalWav, overwrite = true)
                AppResult.Success(finalWav)
            } else {
                val decoded = AudioCapabilityInspector.decodeToStereoPcm(context, Uri.fromFile(tempWav), targetSampleRate = 44_100)
                exporter.exportStereoPcm(
                    stereoPcm = decoded.samplesStereo,
                    sampleRate = decoded.sampleRate,
                    format = outputFormat,
                    bitrateKbps = 192,
                    outputPrefix = outputPrefix
                )
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            AppResult.Error("تعذر تحويل ناتج النطق: ${t.localizedMessage ?: "خطأ"}", t)
        } finally {
            runCatching { tempWav.delete() }
        }
    }

    private fun configureEngineVoice(engine: TextToSpeech, voiceName: String?, rate: Float, pitch: Float) {
        engine.setSpeechRate(rate.coerceIn(0.4f, 2.5f))
        engine.setPitch(pitch.coerceIn(0.4f, 2.0f))
        when (voiceName) {
            "LOCALE_AR" -> engine.language = Locale("ar")
            "LOCALE_EN" -> engine.language = Locale.US
            null -> Unit
            else -> {
                val match = cachedVoices.firstOrNull { it.name == voiceName }
                if (match != null) {
                    engine.voice = match
                }
            }
        }
    }

    fun release() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
    }
}
