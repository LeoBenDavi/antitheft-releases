package com.sonar.antitheft

/**
 * Pure Kotlin helpers for SMS command matching, keyword validation, and alert message formatting.
 */
object CommandValidator {

    fun matchesExactCommand(body: String, keyword: String): Boolean {
        val cleanKeyword = keyword.trim()
        if (cleanKeyword.isEmpty()) return false
        return body.trim().equals(cleanKeyword, ignoreCase = true)
    }

    /**
     * Validates that all three command keywords are non-blank and distinct (case-insensitive).
     * Returns an error message if invalid, or null if valid.
     */
    fun validateKeywords(lockKey: String, alarmKey: String, stopKey: String): String? {
        val lock = lockKey.trim()
        val alarm = alarmKey.trim()
        val stop = stopKey.trim()

        if (lock.isEmpty() || alarm.isEmpty() || stop.isEmpty()) {
            return "All three SMS command keywords must be non-empty."
        }

        val normalized = listOf(
            lock.lowercase(),
            alarm.lowercase(),
            stop.lowercase()
        )
        if (normalized.distinct().size != normalized.size) {
            return "Lock, Alarm, and Stop keywords must each be unique."
        }

        return null
    }

    fun formatAge(ageMs: Long): String {
        val safeMs = ageMs.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1_000L
        return when {
            totalSeconds < 60L -> "${totalSeconds}s ago"
            totalSeconds < 3_600L -> "${totalSeconds / 60L}m ago"
            totalSeconds < 86_400L -> "${totalSeconds / 3_600L}h ago"
            else -> "${totalSeconds / 86_400L}d ago"
        }
    }

    fun formatLocationSms(
        prefix: String,
        lat: Double?,
        lon: Double?,
        accuracyMeters: Int?,
        ageMs: Long?,
        batteryText: String
    ): String {
        return if (lat != null && lon != null) {
            val accPart = accuracyMeters?.let { "Acc: ${it}m" } ?: "Acc: ?"
            val agePart = ageMs?.let { ", ${formatAge(it)}" } ?: ""
            "$prefix ($accPart$agePart | $batteryText): https://maps.google.com/?q=$lat,$lon"
        } else {
            "$prefix ($batteryText): Location unavailable yet; acquiring GPS fix."
        }
    }
}
