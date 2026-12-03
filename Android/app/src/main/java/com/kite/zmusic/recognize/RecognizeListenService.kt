package com.kite.zmusic.recognize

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

/** 切到其他应用后点「开始识别」时，用麦克风前台服务保住录音。 */
class RecognizeListenService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = listeningNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTICE_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTICE_ID, notification)
        }
        return START_NOT_STICKY
    }

    private fun listeningNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    "听歌识别",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("正在听这一段")
            .setContentText("听完就停，不会一直占着麦克风")
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val CHANNEL = "recognize_listen"
        private const val NOTICE_ID = 7101

        fun start(context: Context) {
            val intent = Intent(context, RecognizeListenService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RecognizeListenService::class.java))
        }
    }
}
