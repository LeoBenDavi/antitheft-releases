package com.sonar.antitheft

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

class SmsCommandReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        val subId = intent.getIntExtra(
            "subscription",
            SubscriptionManager.INVALID_SUBSCRIPTION_ID
        )
        val lockKey = Prefs.getLockKeyword(context)
        val alarmKey = Prefs.getAlarmKeyword(context)
        val stopKey = Prefs.getStopKeyword(context)

        val groupedMessages = LinkedHashMap<String, StringBuilder>()
        for (sms in messages) {
            val sender = sms.originatingAddress ?: continue
            val part = sms.messageBody ?: continue
            groupedMessages.getOrPut(sender) { StringBuilder() }.append(part)
        }

        for ((sender, bodyBuilder) in groupedMessages) {
            val body = bodyBuilder.toString()

            when {
                CommandValidator.matchesExactCommand(body, stopKey) -> {
                    val wasActive = Prefs.isAlarmActive(context) || Prefs.isTrackingActive(context)
                    val targets = Prefs.getReplyNumbers(context).toMutableSet().apply {
                        add(sender.trim())
                    }

                    Prefs.setAlarmActive(context, false)
                    Prefs.setTrackingActive(context, false)
                    Prefs.setPreferredSubId(context, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
                    Prefs.clearPendingSimAlert(context)
                    Prefs.clearReplyNumbers(context)
                    AlarmController.stopAlarm()

                    try {
                        context.stopService(Intent(context, AlarmService::class.java))
                    } catch (_: Exception) {
                    }
                    try {
                        context.stopService(Intent(context, TrackingService::class.java))
                    } catch (_: Exception) {
                    }

                    val battery = SmsHelper.getBatterySummary(context)
                    val confirmMsg = if (wasActive) {
                        "STOPPED: AntiTheft alarm silenced and GPS tracking stopped. ($battery)"
                    } else {
                        "STOPPED: No alarm or tracking was active; state cleared. ($battery)"
                    }
                    SmsHelper.sendToTargets(context, targets, confirmMsg, subId)
                }

                CommandValidator.matchesExactCommand(body, lockKey) -> {
                    // 1. Enable Data & GPS FIRST (required on Android 14 before starting location FGS)
                    SmsHelper.enableDataAndLocation(context)
                    // 2. Lock the screen immediately
                    SmsHelper.lockScreen(context)
                    // 3. Persist state and start foreground location loop & recovery notification
                    Prefs.setTrackingActive(context, true)
                    Prefs.addReplyNumber(context, sender)

                    val trackIntent = Intent(context, TrackingService::class.java).apply {
                        putExtra(TrackingService.EXTRA_REPLY_NUMBER, sender)
                        putExtra(TrackingService.EXTRA_SUB_ID, subId)
                    }
                    ContextCompat.startForegroundService(context, trackIntent)
                }

                CommandValidator.matchesExactCommand(body, alarmKey) -> {
                    val alreadyActive = Prefs.isAlarmActive(context)
                    SmsHelper.enableDataAndLocation(context)
                    Prefs.setAlarmActive(context, true)

                    val alarmIntent = Intent(context, AlarmService::class.java).apply {
                        action = AlarmService.ACTION_START_ALARM
                    }
                    ContextCompat.startForegroundService(context, alarmIntent)

                    val battery = SmsHelper.getBatterySummary(context)
                    val confirmMsg = if (alreadyActive) {
                        "ALARM ALREADY ACTIVE: Max-volume siren reinforced. ($battery)"
                    } else {
                        "ALARM STARTED: Max-volume siren is sounding. ($battery)"
                    }
                    SmsHelper.sendSms(context, sender, confirmMsg, subId)
                }
            }
        }
    }
}
