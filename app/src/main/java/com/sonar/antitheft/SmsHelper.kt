package com.sonar.antitheft

import android.Manifest
import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.BatteryManager
import android.os.Build
import android.provider.Settings
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

/**
 * Shared device control, battery/location query, and API 26-34 compatible SMS delivery utilities.
 */
object SmsHelper {

    fun getSmsManager(
        context: Context,
        subId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    ): SmsManager? {
        return try {
            if (subId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)?.createForSubscriptionId(subId)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getSmsManagerForSubscriptionId(subId)
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    context.getSystemService(SmsManager::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    SmsManager.getDefault()
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    fun sendSms(
        context: Context,
        target: String,
        message: String,
        subId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    ): Boolean {
        val cleanTarget = target.trim()
        if (cleanTarget.isEmpty()) return false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }

        val smsManager = getSmsManager(context, subId) ?: getSmsManager(context) ?: return false
        return try {
            val parts = smsManager.divideMessage(message)
            if (parts != null && parts.size > 1) {
                smsManager.sendMultipartTextMessage(cleanTarget, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(cleanTarget, null, message, null, null)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun sendToTargets(
        context: Context,
        targets: Collection<String>,
        message: String,
        subId: Int = SubscriptionManager.INVALID_SUBSCRIPTION_ID
    ) {
        targets.map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .forEach { target ->
                sendSms(context, target, message, subId)
            }
    }

    fun getBatterySummary(context: Context): String {
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        var level = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
        var isCharging = bm?.isCharging ?: false

        if (level !in 0..100) {
            val batteryIntent = context.registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )
            if (batteryIntent != null) {
                val rawLevel = batteryIntent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = batteryIntent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (rawLevel >= 0 && scale > 0) {
                    level = (rawLevel * 100) / scale
                }
                val status = batteryIntent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
            }
        }

        return if (level in 0..100) {
            if (isCharging) "Bat: $level% (Charging)" else "Bat: $level%"
        } else {
            "Bat: ?"
        }
    }

    @SuppressLint("MissingPermission")
    fun getBestLastKnownLocation(context: Context): Location? {
        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        val gps = try {
            if (hasFine) lm.getLastKnownLocation(LocationManager.GPS_PROVIDER) else null
        } catch (_: Exception) {
            null
        }
        val net = try {
            lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        } catch (_: Exception) {
            null
        }

        return when {
            gps != null && net != null -> if (gps.time >= net.time) gps else net
            gps != null -> gps
            else -> net
        }
    }

    fun formatLocationAlert(
        context: Context,
        prefix: String,
        loc: Location?,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        val battery = getBatterySummary(context)
        val ageMs = loc?.let { (nowMs - it.time).coerceAtLeast(0L) }
        return CommandValidator.formatLocationSms(
            prefix = prefix,
            lat = loc?.latitude,
            lon = loc?.longitude,
            accuracyMeters = loc?.accuracy?.toInt(),
            ageMs = ageMs,
            batteryText = battery
        )
    }

    fun lockScreen(context: Context) {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return
        val admin = ComponentName(context, AntiTheftDeviceAdmin::class.java)
        if (dpm.isAdminActive(admin)) {
            dpm.lockNow()
        }
    }

    @Suppress("DEPRECATION")
    fun enableDataAndLocation(context: Context) {
        try {
            Settings.Global.putInt(context.contentResolver, "mobile_data", 1)
            Settings.Secure.putInt(
                context.contentResolver,
                Settings.Secure.LOCATION_MODE,
                Settings.Secure.LOCATION_MODE_HIGH_ACCURACY
            )
        } catch (_: SecurityException) {
            // Will succeed once ADB WRITE_SECURE_SETTINGS command is granted
        }
    }
}
