package com.sonar.antitheft

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val changelog: String,
    val apkUrl: String
)

object UpdateChecker {

    const val DEFAULT_AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1_000L
    private const val HTTP_TIMEOUT_MS = 5_000
    private const val MAX_MANIFEST_BYTES = 64 * 1024

    fun isUpdateAvailable(currentVersionCode: Int, remoteVersionCode: Int): Boolean {
        return remoteVersionCode > currentVersionCode
    }

    fun isValidHttpsUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return false
        return try {
            val uri = URI(trimmed)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }

    fun shouldAutoCheck(
        nowMs: Long,
        lastCheckMs: Long,
        intervalMs: Long = DEFAULT_AUTO_CHECK_INTERVAL_MS
    ): Boolean {
        if (lastCheckMs <= 0L) return true
        if (nowMs < lastCheckMs) return false
        return (nowMs - lastCheckMs) >= intervalMs
    }

    /**
     * Fetches version.json from [manifestUrl] on a background thread and invokes [callback]
     * with either the newer [UpdateInfo], null if already up to date, or a failure.
     */
    fun checkForUpdate(
        manifestUrl: String,
        currentVersionCode: Int,
        callback: (Result<UpdateInfo?>) -> Unit
    ) {
        val cleanUrl = manifestUrl.trim()
        if (!isValidHttpsUrl(cleanUrl)) {
            callback(Result.failure(IllegalArgumentException("Invalid update manifest URL.")))
            return
        }

        Thread({
            val result = runCatching {
                val body = fetchManifestJson(cleanUrl)
                val json = JSONObject(body)
                val versionCode = json.optInt("versionCode", -1)
                val versionName = json.optString("versionName", "").trim()
                val changelog = json.optString("changelog", "").trim()
                val apkUrl = json.optString("apkUrl", "").trim()

                if (versionCode <= 0 || versionName.isEmpty()) {
                    throw IOException("Invalid version manifest payload.")
                }
                if (!isUpdateAvailable(currentVersionCode, versionCode)) {
                    null
                } else {
                    if (!isValidHttpsUrl(apkUrl)) {
                        throw IOException("Invalid APK download URL in update manifest.")
                    }
                    UpdateInfo(
                        versionCode = versionCode,
                        versionName = versionName,
                        changelog = changelog,
                        apkUrl = apkUrl
                    )
                }
            }
            callback(result)
        }, "AntiTheft-UpdateChecker").start()
    }

    private fun fetchManifestJson(manifestUrl: String): String {
        val connection = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = HTTP_TIMEOUT_MS
            readTimeout = HTTP_TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "AntiTheftGuard-Android")
        }
        return try {
            val code = connection.responseCode
            if (code !in 200..299) {
                throw IOException("Update server returned HTTP $code.")
            }
            if (!isValidHttpsUrl(connection.url.toString())) {
                throw IOException("Update manifest redirected to non-HTTPS URL.")
            }
            connection.inputStream.use { input ->
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(4096)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_MANIFEST_BYTES) {
                        throw IOException("Update manifest exceeds maximum allowed size.")
                    }
                    out.write(buffer, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            }
        } finally {
            connection.disconnect()
        }
    }
}
