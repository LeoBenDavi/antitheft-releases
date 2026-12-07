package com.sonar.antitheft

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat

/**
 * Foreground service hosting the anti-theft siren so Android does not throttle background audio,
 * while continuously re-enforcing max alarm volume against hardware volume-down tampering.
 */
class AlarmService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var guardRunning = false

    private val volumeGuardRunnable = object : Runnable {
        override fun run() {
            if (!Prefs.isAlarmActive(this@AlarmService)) {
                guardRunning = false
                return
            }
            AlarmController.enforceMaxVolume(this@AlarmService)
            handler.postDelayed(this, VOLUME_GUARD_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_ALARM) {
            stopAlarmService()
            return START_NOT_STICKY
        }

        if (intent == null && !Prefs.isAlarmActive(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildAlarmNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }

        Prefs.setAlarmActive(this, true)
        AlarmController.startAlarm(this)

        if (!guardRunning) {
            guardRunning = true
            handler.postDelayed(volumeGuardRunnable, VOLUME_GUARD_INTERVAL_MS)
        }

        return START_STICKY
    }

    private fun stopAlarmService() {
        guardRunning = false
        handler.removeCallbacksAndMessages(null)
        Prefs.setAlarmActive(this, false)
        AlarmController.stopAlarm()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        guardRunning = false
        handler.removeCallbacksAndMessages(null)
        AlarmController.stopAlarm()
        super.onDestroy()
    }

    private fun buildAlarmNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle("ANTI-THEFT SIREN ACTIVE")
            .setContentText("Maximum volume alarm is sounding.")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Anti-Theft Siren Alarm",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "anti_theft_alarm_channel"
        const val NOTIF_ID = 9002
        const val ACTION_START_ALARM = "com.sonar.antitheft.START_ALARM"
        const val ACTION_STOP_ALARM = "com.sonar.antitheft.STOP_ALARM"
        private const val VOLUME_GUARD_INTERVAL_MS = 2_000L
    }
}
