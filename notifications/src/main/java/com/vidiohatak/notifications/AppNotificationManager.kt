package com.vidiohatak.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.vidiohatak.domain.AppNotificationRecord
import com.vidiohatak.domain.NotificationRepository
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

class AppNotificationManager(
    private val context: Context,
    private val repository: NotificationRepository
) {
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, _ -> }
    )

    init {
        runCatching { createChannels() }
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channels = listOf(
                NotificationChannel(
                    CHANNEL_DOWNLOADS,
                    "التنزيلات",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "حالة تقدم واكتمال التنزيلات" },
                NotificationChannel(
                    CHANNEL_STUDIO,
                    "الاستوديو والمعالجة",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "إشعارات معالجة الفيديو والصوت والصور" },
                NotificationChannel(
                    CHANNEL_AUTOMATION,
                    "الأتمتة والنسخ الاحتياطي",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "تنبيهات التنظيف التلقائي والنسخ الاحتياطي" }
            )
            manager.createNotificationChannels(channels)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @Volatile
    var privacyHideDetailsProvider: () -> Boolean = { false }

    fun postNotification(
        title: String,
        message: String,
        channelId: String = CHANNEL_STUDIO,
        category: String = "عام",
        notificationId: Int = (System.currentTimeMillis() % Int.MAX_VALUE).toInt(),
        containsSensitiveMediaInfo: Boolean = false
    ) {
        val hideDetails = containsSensitiveMediaInfo || privacyHideDetailsProvider()
        val displayTitle = if (hideDetails) "تحديث فيديوهاتك" else title
        val displayMessage = if (hideDetails) "تمت العملية بنجاح (تم إخفاء التفاصيل لحماية الخصوصية)" else message

        scope.launch {
            runCatching {
                repository.addNotification(
                    AppNotificationRecord(
                        id = UUID.randomUUID().toString(),
                        title = displayTitle,
                        message = displayMessage,
                        category = category
                    )
                )
            }
        }

        if (!hasNotificationPermission()) return

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(displayTitle)
            .setContentText(displayMessage)
            .setVisibility(if (hideDetails) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, builder.build())
        }
    }

    companion object {
        const val CHANNEL_DOWNLOADS = "vidiohatak_downloads"
        const val CHANNEL_STUDIO = "vidiohatak_studio"
        const val CHANNEL_AUTOMATION = "vidiohatak_automation"
    }
}
