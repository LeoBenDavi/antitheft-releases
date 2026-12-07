package com.sonar.antitheft

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckerTest {

    @Test
    fun isUpdateAvailable_comparesVersionCodes() {
        assertFalse(UpdateChecker.isUpdateAvailable(currentVersionCode = 2, remoteVersionCode = 1))
        assertFalse(UpdateChecker.isUpdateAvailable(currentVersionCode = 2, remoteVersionCode = 2))
        assertTrue(UpdateChecker.isUpdateAvailable(currentVersionCode = 2, remoteVersionCode = 3))
    }

    @Test
    fun isValidHttpsUrl_acceptsOnlyHttpsWithHost() {
        assertTrue(
            UpdateChecker.isValidHttpsUrl(
                "https://github.com/owner/antitheft-releases/releases/download/v1.2/app-release.apk"
            )
        )
        assertTrue(
            UpdateChecker.isValidHttpsUrl(
                "  HTTPS://raw.githubusercontent.com/owner/repo/main/version.json  "
            )
        )
        assertFalse(UpdateChecker.isValidHttpsUrl(""))
        assertFalse(UpdateChecker.isValidHttpsUrl("   "))
        assertFalse(UpdateChecker.isValidHttpsUrl("http://github.com/owner/repo"))
        assertFalse(UpdateChecker.isValidHttpsUrl("file:///sdcard/app-release.apk"))
        assertFalse(UpdateChecker.isValidHttpsUrl("javascript:alert(1)"))
        assertFalse(UpdateChecker.isValidHttpsUrl("https:///missing-host"))
    }

    @Test
    fun shouldAutoCheck_respectsThrottleWindow() {
        val dayMs = UpdateChecker.DEFAULT_AUTO_CHECK_INTERVAL_MS
        assertTrue(UpdateChecker.shouldAutoCheck(nowMs = 10_000L, lastCheckMs = 0L))
        assertFalse(UpdateChecker.shouldAutoCheck(nowMs = 1_000_000L + dayMs - 1L, lastCheckMs = 1_000_000L))
        assertTrue(UpdateChecker.shouldAutoCheck(nowMs = 1_000_000L + dayMs, lastCheckMs = 1_000_000L))
        assertFalse(UpdateChecker.shouldAutoCheck(nowMs = 500_000L, lastCheckMs = 1_000_000L))
    }
}
