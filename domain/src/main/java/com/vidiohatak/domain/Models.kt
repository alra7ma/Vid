package com.vidiohatak.domain

enum class MediaType {
    VIDEO, AUDIO, IMAGE, SUBTITLE, UNKNOWN
}

enum class DownloadStatus {
    QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELLED
}

enum class ThemeMode {
    SYSTEM, LIGHT, DARK
}

enum class ColorPaletteId(val displayNameAr: String) {
    OBSIDIAN_CYAN("سماوي ليلي"),
    ROYAL_EMERALD("زمردي فاخر"),
    SUNSET_AMBER("عنبر ذهبي"),
    CRIMSON_ROSE("ياقوتي دافئ"),
    DYNAMIC("ألوان النظام")
}

enum class HomeCardId(val titleAr: String) {
    LINK_BAR("شريط استقبال الروابط"),
    CLIPBOARD_STATUS("حالة الحافظة"),
    QUICK_STATS("الإحصاءات المختصرة"),
    STORAGE_SUMMARY("مساحة التخزين"),
    ACTIVE_DOWNLOADS("التنزيلات الجارية"),
    RECENT_LINKS("الروابط الحديثة"),
    RECENT_VIDEOS("آخر الفيديوهات"),
    TOOL_SHORTCUTS("اختصارات الأدوات")
}

enum class ProjectType(val labelAr: String) {
    VIDEO("مشروع فيديو"),
    AUDIO("مشروع صوتي"),
    PHOTO("مشروع صورة"),
    SUBTITLE("مشروع ترجمة"),
    AI_PLAN("تحليل ذكي")
}

enum class LinkPlatform(val labelAr: String, val brandKey: String) {
    YOUTUBE("YouTube", "youtube"),
    FACEBOOK("Facebook", "facebook"),
    INSTAGRAM("Instagram", "instagram"),
    TIKTOK("TikTok", "tiktok"),
    X_TWITTER("X (Twitter)", "x"),
    DIRECT_MEDIA("ملف وسائط مباشر", "direct"),
    WEB_GENERIC("رابط ويب عام", "web")
}

enum class LinkContentType(val labelAr: String) {
    VIDEO("فيديو"),
    SHORT_VIDEO("فيديو قصير / Shorts"),
    REEL("ريلز (Reel)"),
    LIVE_STREAM("بث مباشر"),
    CHANNEL_OR_PROFILE("قناة / حساب"),
    PLAYLIST("قائمة تشغيل"),
    POST_WITH_MEDIA("منشور وسائط"),
    AUDIO("ملف صوتي"),
    IMAGE("صورة"),
    SHORT_LINK("رابط مختصر"),
    WEBPAGE("صفحة ويب"),
    UNKNOWN("غير محدد")
}

enum class LinkSource(val labelAr: String) {
    MANUAL("إدخال يدوي"),
    CLIPBOARD("الحافظة"),
    SHARE_INTENT("مشاركة خارجية"),
    TXT_IMPORT("ملف TXT"),
    JSON_IMPORT("ملف JSON / Takeout"),
    QR_CODE("ماسح QR")
}

enum class InboxAnalysisStatus(val labelAr: String) {
    PENDING("بانتظار التحليل"),
    ANALYZING("جاري الفحص..."),
    ANALYZED("تم التحليل"),
    DOWNLOAD_ALLOWED("جاهز للتنزيل"),
    OFFICIAL_PLAYBACK_ONLY("تشغيل رسمي فقط"),
    RESTRICTED("مقيّد / غير مسموح"),
    ERROR("تعذر الفحص")
}

enum class ClipboardMode(val labelAr: String, val descriptionAr: String) {
    DETECT_WITH_CONFIRM("كشف مع تأكيد", "يرصد الروابط عند فتح التطبيق ويعرض زر تأكيد قبل التحليل"),
    AUTO_ANALYZE("تحليل تلقائي", "يرصد الرابط عند فتح التطبيق ويحلّله تلقائياً دون بدء تنزيل"),
    AUTO_DOWNLOAD("تنزيل تلقائي", "ينزّل الروابط المباشرة المسموح بها تلقائياً بعد موافقة صريحة"),
    MANUAL("يدوي فقط", "لا يفحص الحافظة تلقائياً؛ اللصق والفحص يتم يدوياً فقط")
}

enum class YouTubeWatchState(val labelAr: String) {
    RECORDED("فيديو مسجل"),
    LIVE("بث مباشر الآن"),
    UPCOMING("عرض قادم / مجدول"),
    PLAYLIST_OR_CHANNEL("قائمة تشغيل أو قناة"),
    UNKNOWN("غير محدد")
}

data class PlatformCapability(
    val platform: LinkPlatform,
    val canRecognizeLink: Boolean,
    val canFetchPublicMetadata: Boolean,
    val canShowThumbnail: Boolean,
    val canPlayOfficially: Boolean,
    val canDirectDownload: Boolean,
    val availableQualitiesDescription: String,
    val knownRestrictions: String
)

data class YouTubeMetadata(
    val videoId: String? = null,
    val channelId: String? = null,
    val playlistId: String? = null,
    val title: String? = null,
    val channelName: String? = null,
    val thumbnailUrl: String? = null,
    val description: String? = null,
    val durationSeconds: Long? = null,
    val publishDate: String? = null,
    val availableQualitiesSummary: String = "الجودات المتاحة تُدار رسمياً داخل تطبيق YouTube أو المتصفح",
    val sourceUrl: String,
    val officialPlaybackUrl: String,
    val watchState: YouTubeWatchState = YouTubeWatchState.UNKNOWN,
    val officialOfflineGuidance: String = "للمشاهدة دون اتصال عبر الميزة الرسمية، افتح الفيديو في تطبيق YouTube واستخدم زر الحفظ الرسمي داخل التطبيق عند توفره لحسابك.",
    val authorizedDirectMediaUrl: String? = null
)

data class LinkInspectionReport(
    val originalUrl: String,
    val normalizedUrl: String,
    val finalUrl: String,
    val isValidSyntax: Boolean,
    val isSecuritySafe: Boolean,
    val securityNote: String? = null,
    val domain: String,
    val platform: LinkPlatform,
    val contentType: LinkContentType,
    val isShortLink: Boolean,
    val isReachable: Boolean,
    val httpStatusCode: Int? = null,
    val isDirectDownloadable: Boolean,
    val capability: PlatformCapability,
    val redirectChain: List<String> = emptyList(),
    val title: String,
    val description: String? = null,
    val thumbnailUrl: String? = null,
    val mimeType: String = "application/octet-stream",
    val mediaType: MediaType = MediaType.UNKNOWN,
    val contentLengthBytes: Long = -1L,
    val supportsRange: Boolean = false,
    val suggestedFileName: String = "",
    val officialPlaybackUrl: String? = null,
    val youtubeMetadata: YouTubeMetadata? = null,
    val errors: List<String> = emptyList(),
    val restrictions: List<String> = emptyList(),
    val inspectedAtMs: Long = System.currentTimeMillis()
) {
    fun toLinkAnalysisResult(): LinkAnalysisResult = LinkAnalysisResult(
        originalUrl = originalUrl,
        resolvedUrl = youtubeMetadata?.authorizedDirectMediaUrl ?: finalUrl,
        title = title,
        suggestedFileName = suggestedFileName.ifBlank { "vidiohatak_media.mp4" },
        mimeType = mimeType,
        mediaType = mediaType,
        contentLengthBytes = contentLengthBytes,
        supportsRange = supportsRange,
        previewImageUrl = thumbnailUrl,
        description = description,
        httpStatusCode = httpStatusCode ?: 0,
        isDirectDownloadable = isDirectDownloadable,
        analyzedAtMs = inspectedAtMs
    )
}

data class SmartInboxItem(
    val id: String,
    val url: String,
    val canonicalUrl: String,
    val title: String,
    val platform: LinkPlatform,
    val contentType: LinkContentType,
    val source: LinkSource,
    val analysisStatus: InboxAnalysisStatus = InboxAnalysisStatus.PENDING,
    val downloadStatus: DownloadStatus? = null,
    val isQueued: Boolean = false,
    val isDirectDownloadable: Boolean = false,
    val mimeType: String = "",
    val thumbnailUrl: String? = null,
    val restrictionReason: String? = null,
    val inspectionJson: String? = null,
    val receivedAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class TakeoutImportItem(
    val url: String,
    val title: String,
    val sourceListName: String,
    val timestampHint: String? = null
)

data class MediaItem(
    val id: String,
    val title: String,
    val uriString: String,
    val filePath: String? = null,
    val mediaType: MediaType,
    val mimeType: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val dateAddedMs: Long = System.currentTimeMillis(),
    val isAppOwned: Boolean = false
)

data class DownloadTask(
    val id: String,
    val url: String,
    val title: String,
    val fileName: String,
    val mimeType: String,
    val mediaType: MediaType,
    val status: DownloadStatus,
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val destinationPath: String? = null,
    val supportsRange: Boolean = false,
    val errorMessage: String? = null,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
    val platform: LinkPlatform = LinkPlatform.DIRECT_MEDIA,
    val thumbnailUrl: String? = null,
    val qualityLabel: String = "الأصل",
    val formatExt: String = "mp4",
    val priority: DownloadPriority = DownloadPriority.NORMAL,
    val queueOrder: Int = 0,
    val averageSpeedBytesPerSec: Long = 0L,
    val etaSeconds: Long? = null,
    val retryCount: Int = 0,
    val maxRetries: Int = 3,
    val tempFilePath: String? = null,
    val audioTrackUrl: String? = null,
    val requiresMuxing: Boolean = false,
    val integrityVerified: Boolean = false,
    val checksumSha256: String? = null
) {
    val progressFraction: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

enum class DownloadPriority(val labelAr: String, val weight: Int) {
    HIGH("عالية", 3),
    NORMAL("عادية", 2),
    LOW("منخفضة", 1)
}

enum class QualityPreset(val labelAr: String, val descriptionAr: String) {
    HIGHEST("أعلى جودة", "اختيار أعلى دقة متاحة فعلياً"),
    SMALLEST("أقل حجم", "اختيار أصغر حجم أو أقل دقة متاحة"),
    BALANCED("جودة متوازنة", "اختيار دقة متوازنة حول 720p"),
    MOBILE_OPTIMIZED("مناسبة للهاتف", "اختيار حتى 1080p مناسب لشاشات الهواتف"),
    DATA_SAVER("توفير البيانات", "اختيار 480p أو أقل لتقليل استهلاك البيانات"),
    BEST_AV("أعلى صوت وصورة", "اختيار أعلى دقة فيديو مع أعلى مسار صوتي"),
    MANUAL("اختيار يدوي", "تحديد الخيار يدوياً من القائمة المتاحة")
}

data class MediaAudioOption(
    val id: String,
    val label: String,
    val language: String? = null,
    val codec: String? = null,
    val bitrateBps: Long? = null,
    val url: String? = null,
    val isDefault: Boolean = false
)

data class MediaQualityOption(
    val id: String,
    val label: String,
    val width: Int? = null,
    val height: Int? = null,
    val fps: Float? = null,
    val expectedSizeBytes: Long? = null,
    val formatExt: String,
    val mimeType: String,
    val videoUrl: String,
    val audioUrl: String? = null,
    val audioInfo: String? = null,
    val hasVideo: Boolean = true,
    val hasAudio: Boolean = true,
    val requiresMuxing: Boolean = false,
    val bitrateBps: Long? = null,
    val isHlsVariant: Boolean = false
)

data class SmartMediaAnalysis(
    val sourceUrl: String,
    val resolvedUrl: String,
    val title: String,
    val platform: LinkPlatform,
    val thumbnailUrl: String? = null,
    val durationMs: Long? = null,
    val authorName: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val resolutionLabel: String? = null,
    val fps: Float? = null,
    val fileFormat: String? = null,
    val mimeType: String,
    val expectedSizeBytes: Long? = null,
    val audioOptions: List<MediaAudioOption> = emptyList(),
    val qualityOptions: List<MediaQualityOption> = emptyList(),
    val supportsRange: Boolean = false,
    val downloadStatusLabel: String = "جاهز للتنزيل",
    val isDownloadable: Boolean = false,
    val isHlsStream: Boolean = false,
    val restrictionNote: String? = null,
    val inspectionReport: LinkInspectionReport
)

data class DownloadSchedulerConfig(
    val wifiOnly: Boolean = false,
    val allowCellular: Boolean = true,
    val askBeforeCellular: Boolean = true,
    val maxConcurrentDownloads: Int = 2,
    val deferOnLowBattery: Boolean = true,
    val minFreeStorageMb: Int = 200,
    val maxRetryCount: Int = 3
)

data class DownloadErrorLogEntry(
    val id: String,
    val taskId: String,
    val taskTitle: String,
    val url: String,
    val errorMessage: String,
    val httpCode: Int? = null,
    val retryAttempt: Int = 0,
    val isPermanent: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class BatchLinkEntry(
    val id: String,
    val rawUrl: String,
    val canonicalUrl: String,
    val title: String,
    val platform: LinkPlatform,
    val isSelected: Boolean = true,
    val analysis: SmartMediaAnalysis? = null,
    val selectedQuality: MediaQualityOption? = null,
    val statusLabel: String = "بانتظار الفحص",
    val canDownload: Boolean = false,
    val restrictionReason: String? = null
)

data class BatchDownloadReport(
    val totalRequested: Int,
    val enqueuedCount: Int,
    val failedAnalysisCount: Int,
    val skippedRestrictedCount: Int,
    val duplicateSkippedCount: Int,
    val details: List<String> = emptyList(),
    val generatedAtMs: Long = System.currentTimeMillis()
)

data class LinkAnalysisResult(
    val originalUrl: String,
    val resolvedUrl: String,
    val title: String,
    val suggestedFileName: String,
    val mimeType: String,
    val mediaType: MediaType,
    val contentLengthBytes: Long,
    val supportsRange: Boolean,
    val previewImageUrl: String? = null,
    val description: String? = null,
    val httpStatusCode: Int = 200,
    val isDirectDownloadable: Boolean = false,
    val analyzedAtMs: Long = System.currentTimeMillis()
)

data class RecentLink(
    val id: String,
    val url: String,
    val title: String,
    val mimeType: String,
    val mediaType: MediaType,
    val contentLengthBytes: Long,
    val isDirectDownloadable: Boolean,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class StudioProject(
    val id: String,
    val name: String,
    val type: ProjectType,
    val sourceUri: String? = null,
    val outputUri: String? = null,
    val notes: String = "",
    val metadataJson: String = "{}",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class SubtitleCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String
)

data class AutomationRule(
    val id: String,
    val title: String,
    val description: String,
    val ruleType: String,
    val enabled: Boolean,
    val intervalHours: Int = 24,
    val lastRunMs: Long? = null
)

data class AppNotificationRecord(
    val id: String,
    val title: String,
    val message: String,
    val category: String,
    val isRead: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class BackupRecord(
    val id: String,
    val fileName: String,
    val encrypted: Boolean,
    val sizeBytes: Long,
    val itemCount: Int,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class StorageSummary(
    val totalDeviceBytes: Long,
    val freeDeviceBytes: Long,
    val appDownloadsBytes: Long,
    val appExportsBytes: Long,
    val appCacheBytes: Long
) {
    val usedDeviceBytes: Long get() = (totalDeviceBytes - freeDeviceBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalDeviceBytes > 0L) (usedDeviceBytes.toFloat() / totalDeviceBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class MediaInspectionReport(
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val bitrateBps: Int,
    val frameRate: Float?,
    val videoMime: String?,
    val audioMime: String?,
    val hardwareVideoDecoders: List<String>,
    val hardwareVideoEncoders: List<String>
)

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val paletteId: ColorPaletteId = ColorPaletteId.OBSIDIAN_CYAN,
    val fontScale: Float = 1.0f,
    val screenReaderBoost: Boolean = false,
    val visibleHomeCards: List<HomeCardId> = HomeCardId.entries,
    val homeCardOrder: List<HomeCardId> = HomeCardId.entries,
    val clipboardMode: ClipboardMode = ClipboardMode.DETECT_WITH_CONFIRM,
    val autoDownloadConsentGranted: Boolean = false,
    val schedulerConfig: DownloadSchedulerConfig = DownloadSchedulerConfig()
)

// ==================== Request 4: Personal Media Library & Ultimate Player ====================

enum class LibraryScope(val labelAr: String) {
    ALL("الكل"),
    VIDEOS("الفيديوهات"),
    IMAGES("الصور"),
    AUDIOS("الصوتيات"),
    SUBTITLES("الترجمات"),
    EXTRACTED_FRAMES("الصور المستخرجة"),
    PROCESSED_FILES("الملفات المعالجة"),
    PROJECTS("المشروعات")
}

enum class LibrarySectionTab(val labelAr: String) {
    FILES("الملفات"),
    FOLDERS("المجلدات"),
    COLLECTIONS("المجموعات"),
    FAVORITES("المفضلة"),
    WATCH_LATER("المشاهدة لاحقاً"),
    RECENT("آخر الملفات")
}

enum class LibrarySortOption(val labelAr: String) {
    NEWEST("الأحدث أولاً"),
    OLDEST("الأقدم أولاً"),
    NAME_ASC("الاسم (أ-ي)"),
    SIZE_DESC("الأكبر حجماً"),
    DURATION_DESC("الأطول مدة"),
    MOST_PLAYED("الأكثر تشغيلاً")
}

enum class LibraryViewMode(val labelAr: String) {
    LIST("عرض القائمة"),
    GRID("العرض الشبكي")
}

enum class LibraryQualityFilter(val labelAr: String) {
    ANY("كل الجودات"),
    UHD_4K("4K (2160p+)"),
    FHD_1080("FHD (1080p)"),
    HD_720("HD (720p)"),
    SD("أقل من 720p")
}

enum class LibraryDateRangeFilter(val labelAr: String, val maxAgeDays: Long?) {
    ALL("كل التواريخ", null),
    TODAY("اليوم", 1L),
    LAST_7_DAYS("آخر 7 أيام", 7L),
    LAST_30_DAYS("آخر 30 يوماً", 30L)
}

enum class LibraryStatusFilter(val labelAr: String) {
    ALL("كل الحالات"),
    FAVORITE("المفضلة فقط"),
    WATCH_LATER("المشاهدة لاحقاً"),
    RESUMABLE("جاري مشاهدتها/تشغيلها"),
    DOWNLOADED("منزّلة"),
    PROCESSED("معالجة")
}

data class MediaCategory(
    val id: String,
    val nameAr: String,
    val isDefault: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis()
)

object DefaultMediaCategories {
    val ALL: List<MediaCategory> = listOf(
        MediaCategory("cat_edu", "تعليم", isDefault = true),
        MediaCategory("cat_ent", "ترفيه", isDefault = true),
        MediaCategory("cat_sports", "رياضة", isDefault = true),
        MediaCategory("cat_news", "أخبار", isDefault = true),
        MediaCategory("cat_religious", "ديني", isDefault = true),
        MediaCategory("cat_family", "عائلي", isDefault = true),
        MediaCategory("cat_travel", "رحلات", isDefault = true),
        MediaCategory("cat_business", "أعمال", isDefault = true),
        MediaCategory("cat_other", "أخرى", isDefault = true)
    )
}

data class MediaMetadataRecord(
    val uriString: String,
    val categoryId: String = "cat_other",
    val isCategoryAutoSuggested: Boolean = false,
    val tags: List<String> = emptyList(),
    val notes: String = "",
    val isFavorite: Boolean = false,
    val watchLater: Boolean = false,
    val collectionName: String? = null,
    val folderName: String = "مساحة التطبيق",
    val lastOpenedAtMs: Long? = null,
    val openCount: Int = 0,
    val lastPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val bitrateBps: Int = 0,
    val platformHint: LinkPlatform? = null,
    val qualityHint: String? = null,
    val fingerprintSha256: String? = null,
    val visualHashHex: String? = null,
    val codecSummary: String? = null,
    val indexedTranscriptText: String = "",
    val indexedScreenText: String = "",
    val subtitleText: String = "",
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class EnrichedMediaItem(
    val media: MediaItem,
    val metadata: MediaMetadataRecord,
    val categoryName: String,
    val scope: LibraryScope,
    val isDownloaded: Boolean = false,
    val isProcessed: Boolean = false,
    val isExtractedFrame: Boolean = false,
    val linkedProjectId: String? = null,
    val downloadStatus: DownloadStatus? = null,
    val sourcePlatform: LinkPlatform? = null,
    val qualityLabel: String? = null
) {
    val effectiveDurationMs: Long get() = metadata.durationMs.takeIf { it > 0L } ?: media.durationMs
    val effectiveWidth: Int get() = metadata.width.takeIf { it > 0 } ?: media.width
    val effectiveHeight: Int get() = metadata.height.takeIf { it > 0 } ?: media.height
    val resolutionLabel: String?
        get() = when {
            !qualityLabel.isNullOrBlank() -> qualityLabel
            effectiveHeight > 0 -> "${effectiveHeight}p"
            else -> null
        }
}

data class SmartSearchQuery(
    val text: String = "",
    val scope: LibraryScope = LibraryScope.ALL,
    val categoryId: String? = null,
    val platform: LinkPlatform? = null,
    val qualityFilter: LibraryQualityFilter = LibraryQualityFilter.ANY,
    val dateRange: LibraryDateRangeFilter = LibraryDateRangeFilter.ALL,
    val statusFilter: LibraryStatusFilter = LibraryStatusFilter.ALL,
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    val minDurationMs: Long? = null,
    val maxDurationMs: Long? = null,
    val folderFilter: String? = null,
    val collectionFilter: String? = null,
    val sortOption: LibrarySortOption = LibrarySortOption.NEWEST
)

enum class DuplicateMatchType(val labelAr: String, val descriptionAr: String) {
    EXACT("متطابقة", "تطابق تام في البصمة الرقمية SHA-256 والحجم"),
    SIMILAR("متشابهة", "تشابه بصري تقريبي في الإطارات والخصائص"),
    DIFFERENT_QUALITY("نسخ مختلفة الجودة", "نفس المحتوى أو الاسم بدقة أو حجم مختلف"),
    POSSIBLE_DUPLICATE("محتملة التكرار", "تشابه في الاسم أو المدة أو بيانات الترميز")
}

data class DuplicateGroup(
    val id: String,
    val matchType: DuplicateMatchType,
    val reasonAr: String,
    val items: List<EnrichedMediaItem>,
    val recommendedKeepUri: String,
    val potentialSavingsBytes: Long
)

data class MediaBookmark(
    val id: String,
    val mediaUri: String,
    val label: String,
    val positionMs: Long,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class LocalPlaylist(
    val id: String,
    val name: String,
    val isAudioOnly: Boolean = false,
    val itemUris: List<String> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

data class LinkedFolder(
    val treeUri: String,
    val displayName: String,
    val addedAtMs: Long = System.currentTimeMillis()
)

enum class PlayerAspectMode(val labelAr: String) {
    FIT("ملاءمة الشاشة"),
    FILL("ملء الإطار"),
    ZOOM("تكبير وقص"),
    FIXED_WIDTH("عرض كامل"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3"),
    RATIO_1_1("1:1")
}

enum class RepeatModeOption(val labelAr: String) {
    OFF("بدون تكرار"),
    ONE("تكرار الملف الحالي"),
    ALL("تكرار القائمة")
}

object PlayerSpeedPresets {
    val ALL: List<Float> = listOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 3.0f, 4.0f)
}

enum class AudioEqPreset(val labelAr: String, val gainsDbRatio: List<Float>) {
    FLAT("قياسي", listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f)),
    BASS_BOOST("جهير عميق", listOf(0.85f, 0.72f, 0.5f, 0.48f, 0.52f)),
    VOCAL_PODCAST("صوت وبودكاست", listOf(0.35f, 0.48f, 0.78f, 0.82f, 0.6f)),
    CLASSICAL("كلاسيكي", listOf(0.65f, 0.55f, 0.5f, 0.6f, 0.72f)),
    TREBLE_CLEAR("وضوح عالٍ", listOf(0.45f, 0.5f, 0.6f, 0.75f, 0.88f)),
    CUSTOM("مخصص", listOf(0.5f, 0.5f, 0.5f, 0.5f, 0.5f))
}

