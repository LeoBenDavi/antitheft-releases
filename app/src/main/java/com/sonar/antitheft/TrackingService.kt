package com.sonar.antitheft

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.telephony.SubscriptionManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class TrackingService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var isTracking = false
    private var latestLocation: Location? = null
    private var preferredSubId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    private var lastLowBatteryAlertMs = 0L
    private lateinit var locationManager: LocationManager
    private var subscriptionManager: SubscriptionManager? = null

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            latestLocation = location
        }
    }

    private val lowBatteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != Intent.ACTION_BATTERY_LOW || !isTracking) return
            val now = System.currentTimeMillis()
            if (now - lastLowBatteryAlertMs < LOW_BATTERY_DEBOUNCE_MS) return
            lastLowBatteryAlertMs = now
            sendAlertToAllTargets("LOW BATTERY SOS")
        }
    }

    private val subscriptionsChangedListener =
        object : SubscriptionManager.OnSubscriptionsChangedListener() {
            override fun onSubscriptionsChanged() {
                SimMonitor.checkAndHandleSimSwap(this@TrackingService)
            }
        }

    private val smsLoopRunnable = object : Runnable {
        override fun run() {
            if (!isTracking) return
            sendCurrentLocationSms()
            // Repeat every 60 seconds so you get live updates even if GPS took time to lock
            handler.postDelayed(this, 60_000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
        registerReceiver(lowBatteryReceiver, IntentFilter(Intent.ACTION_BATTERY_LOW))

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
            == PackageManager.PERMISSION_GRANTED
        ) {
            subscriptionManager = getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE)
                as? SubscriptionManager
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    subscriptionManager?.addOnSubscriptionsChangedListener(
                        mainExecutor,
                        subscriptionsChangedListener
                    )
                } else {
                    @Suppress("DEPRECATION")
                    subscriptionManager?.addOnSubscriptionsChangedListener(subscriptionsChangedListener)
                }
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopTracking()
            return START_NOT_STICKY
        }

        if (intent == null && !Prefs.isTrackingActive(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        intent?.getStringExtra(EXTRA_REPLY_NUMBER)?.let { number ->
            Prefs.addReplyNumber(this, number)
        }
        val incomingSubId = intent?.getIntExtra(
            EXTRA_SUB_ID,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        ) ?: SubscriptionManager.INVALID_SUBSCRIPTION_ID
        if (incomingSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            preferredSubId = incomingSubId
        }

        val notification = buildRecoveryNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }

        Prefs.setTrackingActive(this, true)

        if (intent?.action == ACTION_SEND_IMMEDIATE_ALERT) {
            val prefix = intent.getStringExtra(EXTRA_ALERT_PREFIX) ?: "EMERGENCY ALERT"
            val delayMs = intent.getLongExtra(EXTRA_ALERT_DELAY_MS, 0L).coerceAtLeast(0L)
            if (delayMs > 0L) {
                handler.postDelayed({ sendAlertToAllTargets(prefix) }, delayMs)
            } else {
                sendAlertToAllTargets(prefix)
            }
        }

        if (!isTracking) {
            isTracking = true
            try {
                if (locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                    locationManager.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        5_000L,
                        0f,
                        locationListener,
                        Looper.getMainLooper()
                    )
                }
                if (locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                    locationManager.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        5_000L,
                        0f,
                        locationListener,
                        Looper.getMainLooper()
                    )
                }
            } catch (_: Exception) {
            }

            // Send first SMS after 8 seconds to give GPS/Network a moment to lock on
            handler.postDelayed(smsLoopRunnable, 8_000L)
        }

        return START_STICKY
    }

    private fun sendCurrentLocationSms() {
        val targets = Prefs.getReplyNumbers(this)
        if (targets.isEmpty()) return

        val loc = latestLocation ?: SmsHelper.getBestLastKnownLocation(this)
        val text = if (loc != null) {
            SmsHelper.formatLocationAlert(this, "PHONE LOCATED", loc)
        } else {
            "Data & GPS turned ON (${SmsHelper.getBatterySummary(this)}). Acquiring satellite fix... will retry in 60s."
        }

        SmsHelper.sendToTargets(this, targets, text, preferredSubId)
    }

    private fun sendAlertToAllTargets(prefix: String) {
        val targets = Prefs.getAllAlertTargets(this)
        if (targets.isEmpty()) return

        val loc = latestLocation ?: SmsHelper.getBestLastKnownLocation(this)
        val text = SmsHelper.formatLocationAlert(this, prefix, loc)
        SmsHelper.sendToTargets(this, targets, text, preferredSubId)
    }

    private fun stopTracking() {
        isTracking = false
        Prefs.setTrackingActive(this, false)
        Prefs.clearReplyNumbers(this)
        handler.removeCallbacksAndMessages(null)
        try {
            locationManager.removeUpdates(locationListener)
        } catch (_: Exception) {
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        isTracking = false
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(lowBatteryReceiver)
        } catch (_: Exception) {
        }
        try {
            subscriptionManager?.removeOnSubscriptionsChangedListener(subscriptionsChangedListener)
        } catch (_: Exception) {
        }
        try {
            locationManager.removeUpdates(locationListener)
        } catch (_: Exception) {
        }
        super.onDestroy()
    }

    private fun buildRecoveryNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("HELP - LOST DEVICE")
            .setContentText(Prefs.getRecoveryMessage(this))
            .setStyle(NotificationCompat.BigTextStyle().bigText(Prefs.getRecoveryMessage(this)))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .build()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Anti-Theft Recovery Alert",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "anti_theft_channel"
        const val NOTIF_ID = 9001
        const val ACTION_STOP = "com.sonar.antitheft.STOP_TRACKING"
        const val ACTION_SEND_IMMEDIATE_ALERT = "com.sonar.antitheft.SEND_IMMEDIATE_ALERT"
        const val EXTRA_REPLY_NUMBER = "reply_number"
        const val EXTRA_SUB_ID = "sub_id"
        const val EXTRA_ALERT_PREFIX = "alert_prefix"
        const val EXTRA_ALERT_DELAY_MS = "alert_delay_ms"
        private const val LOW_BATTERY_DEBOUNCE_MS = 5 * 60 * 1_000L
    }
}
