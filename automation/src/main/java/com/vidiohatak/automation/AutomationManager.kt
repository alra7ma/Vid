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
        val existing = repository.rules.first()
        if (existing.isEmpty()) {
            repository.upsertRule(
                AutomationRule(
                    id = "rule_temp_cleanup",
                    title = "تنظيف الملفات المؤقتة دورياً",
                    description = "حذف الملفات المؤقتة الأقدم من 24 ساعة تلقائياً عبر WorkManager دون مساس بملفاتك الأصلية",
                    ruleType = "TEMP_CLEANUP",
                    enabled = false,
                    intervalHours = 24
                )
            )
            repository.upsertRule(
                AutomationRule(
                    id = "rule_storage_guard",
                    title = "مراقبة مساحة التخزين المتاحة",
                    description = "فحص المساحة الحرة عند فتح التطبيق وتنبيهك إذا انخفضت عن 1 جيجابايت",
                    ruleType = "STORAGE_GUARD",
                    enabled = true,
                    intervalHours = 12
                )
            )
        }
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
