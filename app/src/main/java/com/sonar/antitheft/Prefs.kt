package com.sonar.antitheft

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import android.telephony.SubscriptionManager

object Prefs {
    private const val PREF_NAME = "anti_theft_prefs"

    private const val KEY_LOCK_KEYWORD = "lock_keyword"
    private const val KEY_ALARM_KEYWORD = "alarm_keyword"
    private const val KEY_STOP_KEYWORD = "stop_keyword"
    private const val KEY_RECOVERY_MSG = "recovery_msg"
    private const val KEY_TRUSTED_NUMBER = "trusted_number"
    private const val KEY_TRUSTED_NUMBER_2 = "trusted_number_2"

    private const val KEY_TRACKING_ACTIVE = "tracking_active"
    private const val KEY_ALARM_ACTIVE = "alarm_active"
    private const val KEY_REPLY_NUMBERS = "reply_numbers"

    private const val KEY_AUTHORIZED_SIM_IDS = "authorized_sim_ids"
    private const val KEY_SIM_PROTECTION_ARMED = "sim_protection_armed"
    private const val KEY_ALERTED_SIM_IDS = "alerted_sim_ids"
    private const val KEY_PREFERRED_SUB_ID = "preferred_sub_id"
    private const val KEY_PENDING_SIM_ALERT_SUB_IDS = "pending_sim_alert_sub_ids"
    private const val KEY_PENDING_SIM_ALERT_PREFIX = "pending_sim_alert_prefix"
    private const val KEY_PENDING_SIM_ALERT_STARTED_MS = "pending_sim_alert_started_ms"
    private const val KEY_LAST_SIM_ALERT_ATTEMPT_MS = "last_sim_alert_attempt_ms"
    private const val KEY_LAST_SHUTDOWN_ALERT_MS = "last_shutdown_alert_ms"
    private const val KEY_LAST_BOOT_ALERT_MS = "last_boot_alert_ms"
    private const val KEY_ALARM_SOUND_URI = "alarm_sound_uri"
    private const val KEY_ALARM_SOUND_LABEL = "alarm_sound_label"
    private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
    private const val KEY_IGNORED_UPDATE_VERSION = "ignored_update_version"

    @Volatile
    private var migratedCePrefs = false

    private fun prefs(context: Context): SharedPreferences {
        val appCtx = context.applicationContext ?: context
        val dpCtx = appCtx.createDeviceProtectedStorageContext()
        if (!migratedCePrefs) {
            val um = appCtx.getSystemService(UserManager::class.java)
            if (um?.isUserUnlocked == true) {
                try {
                    dpCtx.moveSharedPreferencesFrom(appCtx, PREF_NAME)
                } catch (_: Exception) {
                }
                migratedCePrefs = true
            }
        }
        return dpCtx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun getLockKeyword(context: Context): String =
        prefs(context).getString(KEY_LOCK_KEYWORD, "")?.trim().orEmpty()

    fun getAlarmKeyword(context: Context): String =
        prefs(context).getString(KEY_ALARM_KEYWORD, "")?.trim().orEmpty()

    fun getStopKeyword(context: Context): String =
        prefs(context).getString(KEY_STOP_KEYWORD, "")?.trim().orEmpty()

    fun getRecoveryMessage(context: Context): String =
        prefs(context).getString(
            KEY_RECOVERY_MSG,
            "HELP! This phone is lost/stolen. Please call the owner immediately."
        ) ?: "HELP! This phone is lost/stolen."

    fun getTrustedNumber(context: Context): String =
        prefs(context).getString(KEY_TRUSTED_NUMBER, "")?.trim().orEmpty()

    fun getTrustedNumber2(context: Context): String =
        prefs(context).getString(KEY_TRUSTED_NUMBER_2, "")?.trim().orEmpty()

    fun getTrustedNumbers(context: Context): List<String> =
        listOf(getTrustedNumber(context), getTrustedNumber2(context))
            .filter { it.isNotEmpty() }
            .distinct()

    fun saveAll(
        context: Context,
        lockKeyword: String,
        alarmKeyword: String,
        stopKeyword: String,
        recoveryMsg: String,
        trustedNumber: String,
        trustedNumber2: String = ""
    ) {
        prefs(context).edit()
            .putString(KEY_LOCK_KEYWORD, lockKeyword.trim())
            .putString(KEY_ALARM_KEYWORD, alarmKeyword.trim())
            .putString(KEY_STOP_KEYWORD, stopKeyword.trim())
            .putString(KEY_RECOVERY_MSG, recoveryMsg.trim())
            .putString(KEY_TRUSTED_NUMBER, trustedNumber.trim())
            .putString(KEY_TRUSTED_NUMBER_2, trustedNumber2.trim())
            .apply()
    }

    fun isTrackingActive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_TRACKING_ACTIVE, false)

    fun setTrackingActive(context: Context, active: Boolean) {
        prefs(context).edit().putBoolean(KEY_TRACKING_ACTIVE, active).apply()
    }

    fun isAlarmActive(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ALARM_ACTIVE, false)

    fun setAlarmActive(context: Context, active: Boolean) {
        prefs(context).edit().putBoolean(KEY_ALARM_ACTIVE, active).apply()
    }

    fun getReplyNumbers(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_REPLY_NUMBERS, emptySet())
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.toSet()
            ?: emptySet()

    fun addReplyNumber(context: Context, number: String) {
        val clean = number.trim()
        if (clean.isEmpty()) return
        val updated = getReplyNumbers(context).toMutableSet().apply { add(clean) }
        prefs(context).edit().putStringSet(KEY_REPLY_NUMBERS, updated).apply()
    }

    fun clearReplyNumbers(context: Context) {
        prefs(context).edit().remove(KEY_REPLY_NUMBERS).apply()
    }

    fun getAuthorizedSimIds(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_AUTHORIZED_SIM_IDS, emptySet())
            ?.toSet()
            ?: emptySet()

    fun setAuthorizedSimIds(context: Context, simIds: Set<String>) {
        prefs(context).edit()
            .putStringSet(KEY_AUTHORIZED_SIM_IDS, simIds.toSet())
            .putBoolean(KEY_SIM_PROTECTION_ARMED, simIds.isNotEmpty())
            .remove(KEY_ALERTED_SIM_IDS)
            .remove(KEY_PENDING_SIM_ALERT_SUB_IDS)
            .remove(KEY_PENDING_SIM_ALERT_PREFIX)
            .remove(KEY_PENDING_SIM_ALERT_STARTED_MS)
            .remove(KEY_LAST_SIM_ALERT_ATTEMPT_MS)
            .apply()
    }

    fun isSimProtectionArmed(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SIM_PROTECTION_ARMED, false)

    fun getAlertedSimIds(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ALERTED_SIM_IDS, emptySet())
            ?.toSet()
            ?: emptySet()

    fun markSimAlerted(context: Context, simId: String) {
        val updated = getAlertedSimIds(context).toMutableSet().apply { add(simId) }
        prefs(context).edit().putStringSet(KEY_ALERTED_SIM_IDS, updated).apply()
    }

    fun getPreferredSubId(context: Context): Int =
        prefs(context).getInt(KEY_PREFERRED_SUB_ID, SubscriptionManager.INVALID_SUBSCRIPTION_ID)

    fun setPreferredSubId(context: Context, subId: Int) {
        val editor = prefs(context).edit()
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
            editor.remove(KEY_PREFERRED_SUB_ID)
        } else {
            editor.putInt(KEY_PREFERRED_SUB_ID, subId)
        }
        editor.apply()
    }

    fun getPendingSimAlertSubIds(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_PENDING_SIM_ALERT_SUB_IDS, emptySet())
            ?.toSet()
            ?: emptySet()

    fun getPendingSimAlertPrefix(context: Context): String =
        prefs(context).getString(KEY_PENDING_SIM_ALERT_PREFIX, "").orEmpty()

    fun getPendingSimAlertStartedMs(context: Context): Long =
        prefs(context).getLong(KEY_PENDING_SIM_ALERT_STARTED_MS, 0L)

    fun setPendingSimAlert(
        context: Context,
        simIds: Collection<String>,
        prefix: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val cleanIds = simIds.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        if (cleanIds.isEmpty()) return
        val existingIds = getPendingSimAlertSubIds(context)
        val startedMs = if (existingIds == cleanIds && getPendingSimAlertStartedMs(context) > 0L) {
            getPendingSimAlertStartedMs(context)
        } else {
            nowMs
        }
        prefs(context).edit()
            .putStringSet(KEY_PENDING_SIM_ALERT_SUB_IDS, cleanIds)
            .putString(KEY_PENDING_SIM_ALERT_PREFIX, prefix)
            .putLong(KEY_PENDING_SIM_ALERT_STARTED_MS, startedMs)
            .apply()
    }

    fun clearPendingSimAlert(context: Context) {
        prefs(context).edit()
            .remove(KEY_PENDING_SIM_ALERT_SUB_IDS)
            .remove(KEY_PENDING_SIM_ALERT_PREFIX)
            .remove(KEY_PENDING_SIM_ALERT_STARTED_MS)
            .remove(KEY_LAST_SIM_ALERT_ATTEMPT_MS)
            .apply()
    }

    fun getLastSimAlertAttemptMs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SIM_ALERT_ATTEMPT_MS, 0L)

    fun setLastSimAlertAttemptMs(context: Context, timeMs: Long) {
        prefs(context).edit().putLong(KEY_LAST_SIM_ALERT_ATTEMPT_MS, timeMs).apply()
    }

    fun getLastShutdownAlertMs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_SHUTDOWN_ALERT_MS, 0L)

    fun setLastShutdownAlertMs(context: Context, timeMs: Long) {
        prefs(context).edit().putLong(KEY_LAST_SHUTDOWN_ALERT_MS, timeMs).apply()
    }

    fun getLastBootAlertMs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_BOOT_ALERT_MS, 0L)

    fun setLastBootAlertMs(context: Context, timeMs: Long) {
        prefs(context).edit().putLong(KEY_LAST_BOOT_ALERT_MS, timeMs).apply()
    }

    fun getAlarmSoundUri(context: Context): String? =
        prefs(context).getString(KEY_ALARM_SOUND_URI, null)?.takeIf { it.isNotBlank() }

    fun getAlarmSoundLabel(context: Context): String =
        prefs(context).getString(KEY_ALARM_SOUND_LABEL, "System Default Alarm")
            ?.takeIf { it.isNotBlank() }
            ?: "System Default Alarm"

    fun setAlarmSound(context: Context, uriString: String?, label: String) {
        val editor = prefs(context).edit()
        if (uriString.isNullOrBlank()) {
            editor.remove(KEY_ALARM_SOUND_URI)
        } else {
            editor.putString(KEY_ALARM_SOUND_URI, uriString)
        }
        editor.putString(KEY_ALARM_SOUND_LABEL, label.trim().ifEmpty { "System Default Alarm" })
            .apply()
    }

    fun getLastUpdateCheckMs(context: Context): Long =
        prefs(context).getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)

    fun setLastUpdateCheckMs(context: Context, timeMs: Long) {
        prefs(context).edit().putLong(KEY_LAST_UPDATE_CHECK_MS, timeMs).apply()
    }

    fun getIgnoredUpdateVersion(context: Context): Int =
        prefs(context).getInt(KEY_IGNORED_UPDATE_VERSION, -1)

    fun setIgnoredUpdateVersion(context: Context, versionCode: Int) {
        prefs(context).edit().putInt(KEY_IGNORED_UPDATE_VERSION, versionCode).apply()
    }

    /**
     * Returns all distinct non-blank targets combining persisted SMS reply numbers
     * and all configured Emergency Backup Numbers.
     */
    fun getAllAlertTargets(context: Context): Set<String> {
        val targets = getReplyNumbers(context).toMutableSet()
        targets.addAll(getTrustedNumbers(context))
        return targets
    }
}
