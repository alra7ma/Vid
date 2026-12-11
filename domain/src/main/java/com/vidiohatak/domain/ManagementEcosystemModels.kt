package com.vidiohatak.domain

enum class StorageFileCategory(val labelAr: String) {
    VIDEO("فيديو"),
    AUDIO("صوت"),
    IMAGE("صورة"),
    SUBTITLE("ترجمة"),
    TEMP("ملف مؤقت"),
    OTHER("أخرى")
}

data class StorageFileEntry(
    val path: String,
    val name: String,
    val category: StorageFileCategory,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val locationLabel: String
)

data class StorageCleanupSuggestion(
    val id: String,
    val title: String,
    val description: String,
    val potentialBytes: Long,
    val actionKey: String
)

data class SmartStorageAudit(
    val totalDeviceBytes: Long,
    val usedDeviceBytes: Long,
    val freeDeviceBytes: Long,
    val videosBytes: Long,
    val audiosBytes: Long,
    val imagesBytes: Long,
    val tempFilesBytes: Long,
    val largestFiles: List<StorageFileEntry> = emptyList(),
    val oldFiles: List<StorageFileEntry> = emptyList(),
    val duplicateFilesCount: Int = 0,
    val duplicatePotentialSavingsBytes: Long = 0L,
    val isLowStorageWarning: Boolean = false,
    val minFreeThresholdMb: Int = 200,
    val suggestions: List<StorageCleanupSuggestion> = emptyList(),
    val scannedAtMs: Long = System.currentTimeMillis()
)

// ==================== Private Media Vault ====================

data class VaultEntry(
    val id: String,
    val originalName: String,
    val originalMediaType: MediaType,
    val mimeType: String,
    val encryptedFileName: String,
    val originalSizeBytes: Long,
    val encryptedSizeBytes: Long,
    val originalSourceUri: String? = null,
    val addedAtMs: Long = System.currentTimeMillis()
)

data class VaultStatus(
    val isPinConfigured: Boolean = false,
    val isBiometricEnabled: Boolean = false,
    val isBiometricAvailableOnDevice: Boolean = false,
    val isUnlocked: Boolean = false,
    val autoLockMinutes: Int = 2,
    val hideDetailsInNotifications: Boolean = true,
    val entriesCount: Int = 0,
    val totalEncryptedBytes: Long = 0L,
    val lastUnlockAtMs: Long? = null
)

// ==================== Media Recovery Center ====================

enum class RecoveryIssueType(val labelAr: String) {
    MISSING_PROJECT_SOURCE("ملف مصدر مفقود في المشروع"),
    INCOMPLETE_DOWNLOAD_TEMP("تنزيل غير مكتمل (.vhpart)"),
    ZERO_BYTE_OR_CORRUPTED("ملف تالف أو فارغ (0 بايت)"),
    RECOVERABLE_AUTOSAVE("حفظ تلقائي متاح للاستعادة")
}

data class RecoveryIssue(
    val id: String,
    val type: RecoveryIssueType,
    val title: String,
    val description: String,
    val targetPathOrUri: String?,
    val projectId: String? = null,
    val recoverableSizeBytes: Long = 0L,
    val canAttemptAutoRepair: Boolean = false
)

data class RecoveryScanReport(
    val issues: List<RecoveryIssue> = emptyList(),
    val autosavedTimelineExists: Boolean = false,
    val autosavedTimelineUpdatedMs: Long? = null,
    val scannedAtMs: Long = System.currentTimeMillis()
)

// ==================== Enhanced Project Manager, Versioning & Collaboration ====================

enum class ProjectLifecycleStatus(val labelAr: String) {
    ONGOING("الجارية"),
    DRAFT("المسودات"),
    COMPLETED("المكتملة"),
    FAILED("المتعذرة"),
    SAVED("المحفوظة")
}

data class ProjectExtendedMeta(
    val projectId: String,
    val status: ProjectLifecycleStatus = ProjectLifecycleStatus.DRAFT,
    val categoryLabel: String = "عام",
    val isArchived: Boolean = false,
    val hasMissingAssets: Boolean = false,
    val sessionNotes: String = ""
)

data class ProjectVersionSnapshot(
    val id: String,
    val projectId: String,
    val versionTag: String,
    val summaryNotes: String,
    val sourceUri: String?,
    val outputUri: String?,
    val metadataJson: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class VersionDiffSummary(
    val projectId: String,
    val olderVersion: ProjectVersionSnapshot,
    val newerVersion: ProjectVersionSnapshot,
    val changes: List<String> = emptyList()
)

data class CollaborationComment(
    val id: String,
    val projectId: String,
    val author: String,
    val timestampMs: Long,
    val text: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

enum class SuggestionStatus(val labelAr: String) {
    PENDING("قيد المراجعة"),
    ACCEPTED("مقبول"),
    REJECTED("مرفوض")
}

data class CollaborationSuggestion(
    val id: String,
    val projectId: String,
    val author: String,
    val timestampMs: Long,
    val proposal: String,
    val status: SuggestionStatus = SuggestionStatus.PENDING,
    val createdAtMs: Long = System.currentTimeMillis()
)

// ==================== AI & Voice Assistant & Workflow Recipes ====================

enum class AssistantActionType(val labelAr: String, val requiresConfirmation: Boolean) {
    OPEN_LIBRARY("فتح مكتبتي", false),
    CHECK_CLIPBOARD("فحص الحافظة", false),
    ANALYZE_LINK("تحليل الرابط", false),
    OPEN_LAST_VIDEO("فتح آخر فيديو", false),
    PLAY_LAST_VIDEO("تشغيل آخر فيديو", false),
    SEARCH_VIDEO("البحث عن فيديو", false),
    SHOW_LARGE_FILES("عرض الملفات الكبيرة", false),
    START_ALLOWED_DOWNLOADS("بدء التنزيلات المسموح بها", true),
    PAUSE_DOWNLOADS("إيقاف التنزيلات", true),
    EXTRACT_AUDIO("استخراج الصوت", true),
    CREATE_PHOTO_VIDEO("إنشاء فيديو من الصور", false),
    SEPARATE_VOCALS("فصل الغناء عن الموسيقى", false),
    CREATE_SUBTITLES("إنشاء ترجمة", false),
    CLEAN_RECORDING("تنظيف التسجيل الصوتي", false),
    COMPRESS_VIDEO("ضغط الفيديو", false),
    OPEN_PROJECTS("فتح مشروعاتي", false),
    UNKNOWN("استفسار عام", false)
}

data class ParsedAssistantCommand(
    val rawInput: String,
    val actionType: AssistantActionType,
    val parameter: String? = null,
    val summaryAr: String,
    val requiresConfirmation: Boolean
)

enum class RecipeStepType(val labelAr: String) {
    EXTRACT_AUDIO("استخراج الصوت"),
    CONVERT_MP3("تحويل إلى MP3"),
    NORMALIZE_AUDIO("تطبيع مستوى الصوت"),
    ENHANCE_VOICE("تحسين الصوت وإزالة الضوضاء"),
    BOOST_SPEECH("تعزيز وضوح الكلام"),
    GENERATE_TRANSCRIPT("توليد نص وتوقيتات SRT"),
    ORDER_PHOTOS("ترتيب الصور المختارة"),
    SET_PHOTO_DURATION("تحديد مدة العرض للصور"),
    ADD_BACKGROUND_MUSIC("إضافة موسيقى خلفية"),
    APPLY_TRANSITIONS("تطبيق انتقالات احترافية"),
    ADD_TITLE_OVERLAY("إضافة عنوان ومؤثرات"),
    AUTO_NAME_FILE("تسمية ذكية للملف"),
    EXPORT_AND_SAVE("تصدير وحفظ في المكتبة")
}

data class WorkflowRecipe(
    val id: String,
    val name: String,
    val description: String,
    val isBuiltIn: Boolean = false,
    val steps: List<RecipeStepType> = emptyList(),
    val targetOutputFormat: String = "mp4",
    val lastRunMs: Long? = null
)

data class RecipeBatchRunResult(
    val recipeName: String,
    val processedCount: Int,
    val failedCount: Int,
    val outputPaths: List<String> = emptyList(),
    val logs: List<String> = emptyList()
)

// ==================== LAN Sharing & Transfer ====================

data class LanTransferFileEntry(
    val id: String,
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val mimeType: String
)

data class LanIncomingApprovalRequest(
    val requestId: String,
    val remoteAddress: String,
    val userAgent: String,
    val requestedAction: String,
    val createdAtMs: Long = System.currentTimeMillis()
)

data class LanTransferSessionState(
    val isRunning: Boolean = false,
    val deviceName: String = "",
    val localIp: String? = null,
    val port: Int = 0,
    val serverUrl: String? = null,
    val sharedFiles: List<LanTransferFileEntry> = emptyList(),
    val receivedFiles: List<LanTransferFileEntry> = emptyList(),
    val approvedClients: Set<String> = emptySet(),
    val pendingApproval: LanIncomingApprovalRequest? = null,
    val statusLog: List<String> = emptyList()
)

// ==================== Capability Center & Hardware Detection ====================

enum class CapabilityAvailabilityStatus(val labelAr: String) {
    AVAILABLE("متاح وجاهز"),
    NEEDS_COMPONENT("يحتاج تنزيل مكوّن إضافي"),
    INCOMPATIBLE("غير متوافق مع الجهاز"),
    NEEDS_INTERNET("يحتاج إنترنت"),
    NEEDS_CONSENT("يحتاج موافقة صريحة"),
    EXPERIMENTAL("تجريبي"),
    UNAVAILABLE("غير متاح على الجهاز")
}

data class CapabilityItemReport(
    val id: String,
    val title: String,
    val category: String,
    val status: CapabilityAvailabilityStatus,
    val reasonAr: String
)

data class ExtensionPackSpec(
    val id: String,
    val titleEn: String,
    val titleAr: String,
    val estimatedSizeMb: Int,
    val requiredFreeMb: Int,
    val minimumRamGb: Double,
    val requiresInternetToDownload: Boolean,
    val worksOfflineAfterDownload: Boolean,
    val costNoticeAr: String,
    val includedFeatures: List<String>,
    val status: CapabilityAvailabilityStatus,
    val compatibilityNoteAr: String,
    val installedSizeMb: Int = 0
)

data class DeviceHardwareCapabilities(
    val deviceModel: String,
    val androidVersionLabel: String,
    val supportedAbis: List<String>,
    val cpuCores: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    val totalStorageMb: Long,
    val hwVideoDecoders: List<String>,
    val hwVideoEncoders: List<String>,
    val supportsHevcEncode: Boolean,
    val supportsAv1Decode: Boolean,
    val supportsBiometric: Boolean,
    val hasMicrophone: Boolean,
    val hasCamera: Boolean,
    val recommendedMaxResolution: String,
    val recommendedFps: Int,
    val recommendedThreads: Int,
    val recommendedCodec: String,
    val processingSummaryAr: String
)
