package com.sonar.antitheft

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

/**
 * Handles boot recovery, device shutdown last-gasp alerts, SIM swap detection,
 * and low-battery alerts.
 */
class SystemEventReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> handleBoot(context)

            ACTION_SIM_STATE_CHANGED,
            ACTION_CARRIER_CONFIG_CHANGED -> SimMonitor.checkAndHandleSimSwap(context)

            Intent.ACTION_SHUTDOWN,
            ACTION_QUICKBOOT_POWEROFF -> handleShutdown(context)

            Intent.ACTION_BATTERY_LOW -> handleLowBattery(context)

            ACTION_SIM_ALERT_SENT -> handleSimAlertSent(context, intent)
        }
    }

    private fun handleBoot(context: Context) {
        val trackingWasActive = Prefs.isTrackingActive(context)
        val alarmWasActive = Prefs.isAlarmActive(context)

        if (trackingWasActive) {
            SmsHelper.enableDataAndLocation(context)
            SmsHelper.lockScreen(context)

            val now = System.currentTimeMillis()
            val shouldSendBootAlert =
                now - Prefs.getLastBootAlertMs(context) >= BOOT_ALERT_DEBOUNCE_MS
            if (shouldSendBootAlert) {
                Prefs.setLastBootAlertMs(context, now)
            }

            try {
                val trackIntent = Intent(context, TrackingService::class.java).apply {
                    if (shouldSendBootAlert) {
                        action = TrackingService.ACTION_SEND_IMMEDIATE_ALERT
                        putExtra(
                            TrackingService.EXTRA_ALERT_PREFIX,
                            "DEVICE REBOOTED - Screen locked & tracking resumed"
                        )
                        // Wait 12s after boot so the cellular modem registers on the network
                        putExtra(TrackingService.EXTRA_ALERT_DELAY_MS, BOOT_SMS_DELAY_MS)
                    }
                }
                ContextCompat.startForegroundService(context, trackIntent)
            } catch (_: Exception) {
            }
        }

        if (alarmWasActive) {
            try {
                val alarmIntent = Intent(context, AlarmService::class.java).apply {
                    action = AlarmService.ACTION_START_ALARM
                }
                ContextCompat.startForegroundService(context, alarmIntent)
            } catch (_: Exception) {
            }
        }

        SimMonitor.checkAndHandleSimSwap(context)
    }

    private fun handleShutdown(context: Context) {
        val now = System.currentTimeMillis()
        if (now - Prefs.getLastShutdownAlertMs(context) < SHUTDOWN_DEBOUNCE_MS) return

        val targets = Prefs.getAllAlertTargets(context)
        if (targets.isEmpty()) return

        Prefs.setLastShutdownAlertMs(context, now)
        val pendingResult = goAsync()
        val appCtx = context.applicationContext ?: context
        Thread {
            try {
                val loc = SmsHelper.getBestLastKnownLocation(appCtx)
                val msg = SmsHelper.formatLocationAlert(
                    context = appCtx,
                    prefix = "WARNING - DEVICE SHUTTING DOWN",
                    loc = loc,
                    nowMs = now
                )
                SmsHelper.sendToTargets(appCtx, targets, msg)
                // Brief pause so the radio RIL has a chance to dispatch before shutdown completes
                Thread.sleep(600L)
            } catch (_: Exception) {
            } finally {
                pendingResult.finish()
            }
        }.start()
    }

    private fun handleLowBattery(context: Context) {
        if (!Prefs.isTrackingActive(context)) return
        val targets = Prefs.getAllAlertTargets(context)
        if (targets.isEmpty()) return

        val loc = SmsHelper.getBestLastKnownLocation(context)
        val msg = SmsHelper.formatLocationAlert(
            context = context,
            prefix = "LOW BATTERY SOS",
            loc = loc
        )
        SmsHelper.sendToTargets(context, targets, msg)
    }

    private fun handleSimAlertSent(context: Context, intent: Intent) {
        val alertSubId = intent.getIntExtra(
            EXTRA_ALERT_SUB_ID,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
        val usedSubId = intent.getIntExtra(
            EXTRA_USED_SUB_ID,
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
        val isFallback = intent.getBooleanExtra(EXTRA_IS_FALLBACK, false)

        if (resultCode == Activity.RESULT_OK) {
            val pendingIds = Prefs.getPendingSimAlertSubIds(context).toMutableSet()
            if (alertSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                pendingIds.add(alertSubId.toString())
            }
            pendingIds.forEach { Prefs.markSimAlerted(context, it) }
            Prefs.clearPendingSimAlert(context)

            if (isFallback && usedSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                Prefs.setPreferredSubId(context, usedSubId)
                try {
                    val updateSubIntent = Intent(context, TrackingService::class.java).apply {
                        putExtra(TrackingService.EXTRA_SUB_ID, usedSubId)
                    }
                    ContextCompat.startForegroundService(context, updateSubIntent)
                } catch (_: Exception) {
                }
            }
            return
        }

        if (Prefs.getPendingSimAlertSubIds(context).isEmpty()) return
        try {
            val retryIntent = Intent(context, TrackingService::class.java).apply {
                action = TrackingService.ACTION_RETRY_SIM_SWAP_ALERT
                putExtra(TrackingService.EXTRA_FAILED_SUB_ID, usedSubId)
            }
            ContextCompat.startForegroundService(context, retryIntent)
        } catch (_: Exception) {
        }
    }

    companion object {
        const val ACTION_SIM_ALERT_SENT = "com.sonar.antitheft.SIM_ALERT_SENT"
        const val EXTRA_ALERT_SUB_ID = "alert_sub_id"
        const val EXTRA_USED_SUB_ID = "used_sub_id"
        const val EXTRA_IS_FALLBACK = "is_fallback"
        private const val ACTION_SIM_STATE_CHANGED = "android.intent.action.SIM_STATE_CHANGED"
        private const val ACTION_CARRIER_CONFIG_CHANGED =
            "android.telephony.action.CARRIER_CONFIG_CHANGED"
        private const val ACTION_QUICKBOOT_POWEROFF = "android.intent.action.QUICKBOOT_POWEROFF"
        private const val SHUTDOWN_DEBOUNCE_MS = 15_000L
        private const val BOOT_ALERT_DEBOUNCE_MS = 60_000L
        private const val BOOT_SMS_DELAY_MS = 12_000L
    }
}
