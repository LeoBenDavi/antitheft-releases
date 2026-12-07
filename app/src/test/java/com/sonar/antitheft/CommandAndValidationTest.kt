package com.sonar.antitheft

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandAndValidationTest {

    @Test
    fun matchesExactCommand_handlesTrimmingAndCase() {
        assertTrue(CommandValidator.matchesExactCommand("  cmd alarm ", "CMD ALARM"))
        assertFalse(CommandValidator.matchesExactCommand("please CMD ALARM now", "CMD ALARM"))
        assertFalse(CommandValidator.matchesExactCommand("CMD ALARM", "   "))
    }

    @Test
    fun validateKeywords_rejectsBlankAndDuplicates() {
        assertNotNull(CommandValidator.validateKeywords("", "CMD ALARM", "CMD STOP"))
        assertNotNull(CommandValidator.validateKeywords("CMD LOCK", "cmd lock", "CMD STOP"))
        assertNotNull(CommandValidator.validateKeywords("CMD LOCK", "CMD ALARM", "  Cmd Alarm "))
        assertNull(CommandValidator.validateKeywords("CMD LOCK", "CMD ALARM", "CMD STOP"))
    }

    @Test
    fun formatAge_formatsAllRanges() {
        assertEquals("0s ago", CommandValidator.formatAge(-500L))
        assertEquals("45s ago", CommandValidator.formatAge(45_000L))
        assertEquals("5m ago", CommandValidator.formatAge(5 * 60_000L))
        assertEquals("3h ago", CommandValidator.formatAge(3 * 3_600_000L))
        assertEquals("2d ago", CommandValidator.formatAge(2 * 86_400_000L))
    }

    @Test
    fun formatLocationSms_includesAccuracyAgeBatteryAndMapsLink() {
        val withLoc = CommandValidator.formatLocationSms(
            prefix = "PHONE LOCATED",
            lat = 37.421998,
            lon = -122.084,
            accuracyMeters = 12,
            ageMs = 15_000L,
            batteryText = "Bat: 64%"
        )
        assertTrue(withLoc.contains("PHONE LOCATED (Acc: 12m, 15s ago | Bat: 64%)"))
        assertTrue(withLoc.contains("https://maps.google.com/?q=37.421998,-122.084"))

        val withoutLoc = CommandValidator.formatLocationSms(
            prefix = "LOW BATTERY SOS",
            lat = null,
            lon = null,
            accuracyMeters = null,
            ageMs = null,
            batteryText = "Bat: 9%"
        )
        assertEquals(
            "LOW BATTERY SOS (Bat: 9%): Location unavailable yet; acquiring GPS fix.",
            withoutLoc
        )
    }
}
