package com.vidiohatak.ai

import com.vidiohatak.domain.AssistantActionType
import com.vidiohatak.domain.ParsedAssistantCommand

class AssistantCommandRouter {

    fun parseCommand(rawInput: String): ParsedAssistantCommand {
        val text = rawInput.trim()
        val lower = normalizeArabic(text.lowercase())

        return when {
            lower.contains("فيديوهاتي") || lower.contains("المكتبه") || lower.contains("افتح المكتبه") ->
                cmd(text, AssistantActionType.OPEN_LIBRARY, null, "فتح مكتبة الوسائط «مكتبتي»")

            lower.contains("مشروعاتي") || lower.contains("مشاريعي") || lower.contains("المشاريع") ->
                cmd(text, AssistantActionType.OPEN_PROJECTS, null, "فتح مدير المشروعات «مشاريعي»")

            lower.contains("الحافظه") || lower.contains("clipboard") ->
                cmd(text, AssistantActionType.CHECK_CLIPBOARD, null, "فحص الحافظة بحثاً عن روابط صالحة")

            lower.contains("حلل الرابط") || lower.contains("فحص الرابط") || lower.contains("http") -> {
                val url = Regex("https?://\\S+").find(text)?.value
                cmd(text, AssistantActionType.ANALYZE_LINK, url, "تحليل الرابط${if (url != null) ": $url" else " الحالي"}")
            }

            lower.contains("شغل اخر فيديو") || lower.contains("تشغيل اخر فيديو") ->
                cmd(text, AssistantActionType.PLAY_LAST_VIDEO, null, "تشغيل أحدث فيديو في المكتبة")

            lower.contains("افتح اخر فيديو") || lower.contains("اخر فيديو") ->
                cmd(text, AssistantActionType.OPEN_LAST_VIDEO, null, "فتح تفاصيل أحدث فيديو في المكتبة")

            lower.contains("ابحث عن") || lower.startsWith("بحث ") || lower.contains("search ") -> {
                val q = extractSearchQuery(text)
                cmd(text, AssistantActionType.SEARCH_VIDEO, q, "البحث في المكتبة عن: «$q»")
            }

            lower.contains("الملفات الكبيره") || lower.contains("حجم كبير") || lower.contains("مساحه") ->
                cmd(text, AssistantActionType.SHOW_LARGE_FILES, null, "عرض أكبر الملفات في مدير التخزين الذكي")

            lower.contains("ابدا التنزيلات") || lower.contains("استئناف التنزيلات") ->
                cmd(text, AssistantActionType.START_ALLOWED_DOWNLOADS, null, "بدء واستئناف التنزيلات المسموح بها في الطابور")

            lower.contains("اوقف التنزيلات") || lower.contains("ايقاف التنزيلات") || lower.contains("توقف التنزيل") ->
                cmd(text, AssistantActionType.PAUSE_DOWNLOADS, null, "إيقاف التنزيلات الجارية مؤقتاً")

            lower.contains("استخرج الصوت") || lower.contains("استخراج الصوت") ->
                cmd(text, AssistantActionType.EXTRACT_AUDIO, null, "فتح استوديو استخراج الصوت أو تنفيذه على آخر فيديو")

            lower.contains("فيديو من الصور") || lower.contains("صور الى فيديو") ->
                cmd(text, AssistantActionType.CREATE_PHOTO_VIDEO, null, "فتح أداة إنشاء فيديو من الصور")

            lower.contains("افصل الغناء") || lower.contains("فصل الغناء") || lower.contains("فصل الصوت") ->
                cmd(text, AssistantActionType.SEPARATE_VOCALS, null, "فتح أداة فصل الغناء عن الموسيقى")

            lower.contains("انشئ ترجمه") || lower.contains("ترجمه") || lower.contains("تفريغ") ->
                cmd(text, AssistantActionType.CREATE_SUBTITLES, null, "فتح استوديو التفريغ والترجمة")

            lower.contains("نظف التسجيل") || lower.contains("تنقيه الصوت") || lower.contains("تنظيف الصوت") ->
                cmd(text, AssistantActionType.CLEAN_RECORDING, null, "فتح استوديو الصوت لتنظيف التسجيل الصوتي")

            lower.contains("اضغط الفيديو") || lower.contains("ضغط الفيديو") ->
                cmd(text, AssistantActionType.COMPRESS_VIDEO, null, "فتح استوديو الفيديو لضغط الملف وتقليل الحجم")

            else ->
                cmd(text, AssistantActionType.UNKNOWN, text, "استفسار ذكي عام للمساعد")
        }
    }

    private fun cmd(
        raw: String,
        type: AssistantActionType,
        param: String?,
        summaryAr: String
    ) = ParsedAssistantCommand(
        rawInput = raw,
        actionType = type,
        parameter = param,
        summaryAr = summaryAr,
        requiresConfirmation = type.requiresConfirmation
    )

    private fun extractSearchQuery(original: String): String {
        val markers = listOf("ابحث عن فيديو", "ابحث عن", "بحث عن", "بحث", "search for", "search")
        val lower = original.lowercase()
        for (m in markers) {
            val idx = lower.indexOf(m)
            if (idx >= 0) {
                val tail = original.substring(idx + m.length).trim(' ', ':', '«', '»', '"')
                if (tail.isNotBlank()) return tail
            }
        }
        return original.trim()
    }

    private fun normalizeArabic(input: String): String {
        return input
            .replace('أ', 'ا')
            .replace('إ', 'ا')
            .replace('آ', 'ا')
            .replace('ة', 'ه')
            .replace('ى', 'ي')
            .replace(Regex("[\\u064B-\\u065F]"), "")
    }
}
