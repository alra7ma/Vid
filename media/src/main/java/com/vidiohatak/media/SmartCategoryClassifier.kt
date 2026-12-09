package com.vidiohatak.media

import com.vidiohatak.domain.DefaultMediaCategories

data class CategorySuggestion(
    val categoryId: String,
    val categoryNameAr: String,
    val matchedKeyword: String?
)

object SmartCategoryClassifier {

    private val keywordRules: List<Pair<String, List<String>>> = listOf(
        "cat_edu" to listOf(
            "تعليم", "شرح", "درس", "دورة", "كورس", "محاضرة", "جامع", "امتحان", "برمجة",
            "tutorial", "course", "lecture", "lesson", "learn", "coding", "kotlin", "study", "academy"
        ),
        "cat_sports" to listOf(
            "رياض", "كرة", "مبارا", "هدف", "أهداف", "دوري", "ملخص", "تمرين", "جيم", "لياقة",
            "football", "soccer", "goal", "match", "highlights", "fitness", "workout", "nba", "fifa"
        ),
        "cat_news" to listOf(
            "أخبار", "خبر", "عاجل", "نشرة", "تقرير", "مؤتمر", "صحف", "سياس", "اقتصاد",
            "news", "breaking", "report", "live", "cnn", "bbc", "press"
        ),
        "cat_religious" to listOf(
            "ديني", "قرآن", "تلاوة", "سورة", "خطبة", "تفسير", "حديث", "دعاء", "أذكار", "إسلام",
            "quran", "surah", "sermon", "islamic", "dua", "hadith", "recitation"
        ),
        "cat_family" to listOf(
            "عائل", "زفاف", "فرح", "حفل", "عيد", "أطفال", "ذكريات", "منزل", "أسرة",
            "family", "wedding", "birthday", "kids", "home", "baby"
        ),
        "cat_travel" to listOf(
            "رحل", "سفر", "سياحة", "فلوغ", "مدينة", "جولة", "مطار", "بحر", "جبل",
            "travel", "vlog", "trip", "tour", "vacation", "airport", "adventure"
        ),
        "cat_business" to listOf(
            "أعمال", "شركة", "اجتماع", "عرض", "تسويق", "مبيعات", "مشروع", "تجارة", "إدارة",
            "business", "meeting", "pitch", "marketing", "finance", "startup", "invoice"
        ),
        "cat_ent" to listOf(
            "ترفيه", "موسيقى", "أغنية", "فيلم", "مسلسل", "كوميد", "تحدي", "ألعاب", "تريلر", "أنشودة",
            "music", "song", "audio", "movie", "trailer", "comedy", "gaming", "vlog", "podcast", "reel"
        )
    )

    fun suggestCategory(
        title: String,
        folderName: String = "",
        notes: String = "",
        tags: List<String> = emptyList(),
        subtitleText: String = "",
        transcriptText: String = ""
    ): CategorySuggestion {
        val haystack = buildString {
            append(title).append(' ')
            append(folderName).append(' ')
            append(notes).append(' ')
            append(tags.joinToString(" ")).append(' ')
            append(subtitleText.take(600)).append(' ')
            append(transcriptText.take(600))
        }.lowercase()

        var bestCategoryId = "cat_other"
        var bestKeyword: String? = null
        var bestScore = 0

        for ((catId, keywords) in keywordRules) {
            var score = 0
            var firstHit: String? = null
            for (kw in keywords) {
                if (haystack.contains(kw)) {
                    score++
                    if (firstHit == null) firstHit = kw
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestCategoryId = catId
                bestKeyword = firstHit
            }
        }

        val name = DefaultMediaCategories.ALL.firstOrNull { it.id == bestCategoryId }?.nameAr ?: "أخرى"
        return CategorySuggestion(
            categoryId = bestCategoryId,
            categoryNameAr = name,
            matchedKeyword = bestKeyword
        )
    }
}
