package com.vidiohatak.automation

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.vidiohatak.domain.AutomationRepository
import com.vidiohatak.domain.AutomationRule
import com.vidiohatak.notifications.AppNotificationManager
import com.vidiohatak.storage.StorageWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.util.concurrent.TimeUnit

object AutomationDependencies {
    lateinit var storageManager: StorageWorkspaceManager
    lateinit var automationRepository: AutomationRepository
    lateinit var notificationManager: AppNotificationManager

    fun isInitialized(): Boolean =
        ::storageManager.isInitialized &&
            ::automationRepository.isInitialized &&
            ::notificationManager.isInitialized
}

class AutoCleanupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!AutomationDependencies.isInitialized()) return Result.failure()
        return try {
            val freed = AutomationDependencies.storageManager.clearOldTempFiles(olderThanMs = 24L * 3600L * 1000L)
            AutomationDependencies.automationRepository.markExecuted("rule_temp_cleanup", System.currentTimeMillis())
            if (freed > 0L) {
                runCatching {
                    AutomationDependencies.notificationManager.postNotification(
                        title = "تنظيف تلقائي للمساحة",
                        message = "تم تحرير مساحة من الملفات المؤقتة بنجاح",
                        channelId = AppNotificationManager.CHANNEL_AUTOMATION,
                        category = "الأتمتة"
                    )
                }
            }
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            Result.failure()
        }
    }
}

class AutomationManager(
    private val context: Context,
    private val repository: AutomationRepository,
    private val storageManager: StorageWorkspaceManager
) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }

    suspend fun ensureDefaultRules() {
        val existingIds = repository.rules.first().map { it.id }.toSet()
        val defaults = listOf(
            AutomationRule(
                id = "rule_link_inbox",
                title = "إضافة الروابط المستلمة إلى صندوق الروابط",
                description = "عند استلام رابط من المشاركة أو الحافظة يتم إدراجه في صندوق الروابط الذكي دون بدء تنزيل صامت.",
                ruleType = "LINK_INBOX",
                enabled = true,
                intervalHours = 0
            ),
            AutomationRule(
                id = "rule_auto_classify",
                title = "تصنيف التنزيلات المكتملة في المكتبة",
                description = "عند اكتمال التنزيل يتم فحص نوع الملف وعنوانه وتصنيفه في أقسام المكتبة تلقائياً.",
                ruleType = "AUTO_CLASSIFY_DOWNLOAD",
                enabled = true,
                intervalHours = 0
            ),
            AutomationRule(
                id = "rule_large_file_warn",
                title = "التحذير من الملفات كبيرة الحجم",
                description = "عند رصد ملف أو تنزيل يتجاوز 500 MB يظهر تنبيه لمراجعة المساحة المتاحة.",
                ruleType = "LARGE_FILE_WARN",
                enabled = true,
                intervalHours = 12
            ),
            AutomationRule(
                id = "rule_processing_notify",
                title = "إشعار عند انتهاء المعالجة الثقيلة",
                description = "إرسال إشعار فوري فور اكتمال تصدير أو معالجة ملفات الفيديو والصوت والذكاء.",
                ruleType = "PROCESSING_NOTIFY",
                enabled = true,
                intervalHours = 0
            ),
            AutomationRule(
                id = "rule_duplicate_alert",
                title = "التنبيه عند اكتشاف ملفات مكررة",
                description = "إشعارك بوجود ملفات متطابقة أو متقاربة مع عرض اقتراحات المراجعة اليدوية.",
                ruleType = "DUPLICATE_ALERT",
                enabled = true,
                intervalHours = 24
            ),
            AutomationRule(
                id = "rule_low_storage_pause",
                title = "إيقاف المهام الجديدة عند انخفاض المساحة",
                description = "منع بدء تنزيلات أو عمليات تصدير جديدة إذا انخفضت المساحة الحرة عن الحد الأدنى المحدد.",
                ruleType = "LOW_STORAGE_GUARD",
                enabled = true,
                intervalHours = 1
            ),
            AutomationRule(
                id = "rule_wifi_resume",
                title = "استئناف التنزيلات المسموح بها عند توفر Wi-Fi",
                description = "عند عودة الاتصال بشبكة Wi-Fi تُستأنف المهام المسموح بها في الطابور تلقائياً.",
                ruleType = "WIFI_RESUME",
                enabled = true,
                intervalHours = 0
            ),
            AutomationRule(
                id = "rule_import_classify_prompt",
                title = "اقتراح التصنيف عند إضافة فيديو جديد",
                description = "عرض اقتراح سريع لتصنيف الفيديوهات المضافة حديثاً أو ضمّها لقائمة تشغيل.",
                ruleType = "IMPORT_CLASSIFY_PROMPT",
                enabled = true,
                intervalHours = 0
            ),
            AutomationRule(
                id = "rule_temp_cleanup",
                title = "تنظيف الملفات المؤقتة دورياً",
                description = "حذف الملفات المؤقتة الأقدم من 24 ساعة عبر WorkManager دون مساس بملفاتك الأصلية.",
                ruleType = "TEMP_CLEANUP",
                enabled = false,
                intervalHours = 24
            ),
            AutomationRule(
                id = "rule_storage_guard",
                title = "مراقبة مساحة التخزين المتاحة",
                description = "فحص المساحة الحرة عند فتح التطبيق وتنبيهك إذا انخفضت عن الحد الموصى به.",
                ruleType = "STORAGE_GUARD",
                enabled = true,
                intervalHours = 12
            )
        )
        defaults.filter { it.id !in existingIds }.forEach { rule ->
            repository.upsertRule(rule)
        }
    }

    suspend fun isRuleEnabled(ruleId: String): Boolean {
        return repository.rules.first().firstOrNull { it.id == ruleId }?.enabled == true
    }

    suspend fun setRuleEnabled(ruleId: String, enabled: Boolean) {
        repository.toggleRule(ruleId, enabled)
        if (ruleId == "rule_temp_cleanup") {
            runCatching {
                if (enabled) {
                    val request = PeriodicWorkRequestBuilder<AutoCleanupWorker>(24, TimeUnit.HOURS).build()
                    workManager.enqueueUniquePeriodicWork(
                        "vidiohatak_auto_cleanup",
                        ExistingPeriodicWorkPolicy.UPDATE,
                        request
                    )
                } else {
                    workManager.cancelUniqueWork("vidiohatak_auto_cleanup")
                }
            }
        }
    }

    suspend fun runRuleNow(ruleId: String): Long {
        val freed = if (ruleId == "rule_temp_cleanup") {
            storageManager.clearTempCache()
        } else {
            0L
        }
        repository.markExecuted(ruleId, System.currentTimeMillis())
        return freed
    }
}
