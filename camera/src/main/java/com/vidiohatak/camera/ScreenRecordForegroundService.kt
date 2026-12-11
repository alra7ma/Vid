package com.vidiohatak.camera

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

class ScreenRecordForegroundService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                isRunning = false
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val includeMicType = intent.getBooleanExtra(EXTRA_INCLUDE_MIC_FGS, false)
                ensureChannel()
                val notification = buildNotification(this)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && includeMicType) {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    } else {
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                    }
                    startForeground(NOTIFICATION_ID, notification, fgsType)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
                isRunning = true
                onForegroundReady?.invoke()
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "مسجل شاشة فيديوهاتك",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "إشعار نشط أثناء تسجيل شاشة الجهاز"
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun buildNotification(context: Context): Notification {
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("فيديوهاتك — تسجيل الشاشة نشط")
            .setContentText("يتم تسجيل محتوى الشاشة بأمان وبموافقتك")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "vidiohatak_screen_record"
        const val NOTIFICATION_ID = 44019
        const val ACTION_START = "com.vidiohatak.camera.ACTION_START_SCREEN_RECORD_FGS"
        const val ACTION_STOP = "com.vidiohatak.camera.ACTION_STOP_SCREEN_RECORD_FGS"
        const val EXTRA_INCLUDE_MIC_FGS = "extra_include_mic_fgs"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var onForegroundReady: (() -> Unit)? = null
    }
}
