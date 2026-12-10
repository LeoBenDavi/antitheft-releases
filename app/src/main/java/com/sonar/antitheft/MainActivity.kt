package com.sonar.antitheft

import android.Manifest
import android.app.admin.DevicePolicyManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.telephony.SubscriptionManager
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var rootView: View
    private lateinit var tvOverallStatus: TextView
    private lateinit var badgeSms: TextView
    private lateinit var badgeLocation: TextView
    private lateinit var badgeAdmin: TextView
    private lateinit var badgeSecure: TextView
    private lateinit var badgeSim: TextView
    private lateinit var badgeBattery: TextView
    private lateinit var tvSimStatus: TextView
    private lateinit var tvAlarmSoundLabel: TextView
    private lateinit var tvAppVersion: TextView
    private lateinit var btnCheckUpdates: MaterialButton
    private lateinit var adbHintCard: MaterialCardView
    private lateinit var helpContentContainer: LinearLayout
    private lateinit var btnToggleHelp: MaterialButton

    private lateinit var etLockKeyword: TextInputEditText
    private lateinit var etAlarmKeyword: TextInputEditText
    private lateinit var etStopKeyword: TextInputEditText
    private lateinit var etTrustedNumber: TextInputEditText
    private lateinit var etTrustedNumber2: TextInputEditText
    private lateinit var etRecoveryMessage: TextInputEditText

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // Request background location separately after foreground location is granted
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            bgLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        updateStatus()
    }

    private val bgLocationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        updateStatus()
    }

    private val ringtonePickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) return@registerForActivityResult
        val data = result.data ?: return@registerForActivityResult
        val pickedUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            data.getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
        }
        deleteCustomAlarmFile()
        if (pickedUri == null) {
            Prefs.setAlarmSound(this, null, "System Default Alarm")
        } else {
            val title = try {
                RingtoneManager.getRingtone(this, pickedUri)?.getTitle(this)
            } catch (_: Exception) {
                null
            } ?: "Selected Alarm Tone"
            Prefs.setAlarmSound(this, pickedUri.toString(), title)
        }
        tvAlarmSoundLabel.text = Prefs.getAlarmSoundLabel(this)
        tvAppVersion.text = "Installed: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        showMessage("Siren sound updated: ${Prefs.getAlarmSoundLabel(this)}")
    }

    private val audioFilePickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            importCustomAudioFile(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        rootView = findViewById(R.id.mainScroll)
        tvOverallStatus = findViewById(R.id.tvOverallStatus)
        badgeSms = findViewById(R.id.badgeSms)
        badgeLocation = findViewById(R.id.badgeLocation)
        badgeAdmin = findViewById(R.id.badgeAdmin)
        badgeSecure = findViewById(R.id.badgeSecure)
        badgeSim = findViewById(R.id.badgeSim)
        badgeBattery = findViewById(R.id.badgeBattery)
        tvSimStatus = findViewById(R.id.tvSimStatus)
        tvAlarmSoundLabel = findViewById(R.id.tvAlarmSoundLabel)
        tvAppVersion = findViewById(R.id.tvAppVersion)
        btnCheckUpdates = findViewById(R.id.btnCheckUpdates)
        adbHintCard = findViewById(R.id.adbHintCard)
        helpContentContainer = findViewById(R.id.helpContentContainer)
        btnToggleHelp = findViewById(R.id.btnToggleHelp)

        etLockKeyword = findViewById(R.id.etLockKeyword)
        etAlarmKeyword = findViewById(R.id.etAlarmKeyword)
        etStopKeyword = findViewById(R.id.etStopKeyword)
        etTrustedNumber = findViewById(R.id.etTrustedNumber)
        etTrustedNumber2 = findViewById(R.id.etTrustedNumber2)
        etRecoveryMessage = findViewById(R.id.etRecoveryMessage)

        etLockKeyword.setText(Prefs.getLockKeyword(this))
        etAlarmKeyword.setText(Prefs.getAlarmKeyword(this))
        etStopKeyword.setText(Prefs.getStopKeyword(this))
        etTrustedNumber.setText(Prefs.getTrustedNumber(this))
        etTrustedNumber2.setText(Prefs.getTrustedNumber2(this))
        etRecoveryMessage.setText(Prefs.getRecoveryMessage(this))
        tvAlarmSoundLabel.text = Prefs.getAlarmSoundLabel(this)
        tvAppVersion.text = "Installed: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"

        findViewById<MaterialButton>(R.id.btnGrantPermissions).setOnClickListener {
            requestAllPermissions()
        }

        findViewById<MaterialButton>(R.id.btnEnableAdmin).setOnClickListener {
            val adminComponent = ComponentName(this, AntiTheftDeviceAdmin::class.java)
            val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                putExtra(
                    DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                    "Required to immediately lock your screen when the anti-theft SMS arrives."
                )
            }
            startActivity(intent)
        }

        findViewById<MaterialButton>(R.id.btnAuthorizeSim).setOnClickListener {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
                != PackageManager.PERMISSION_GRANTED
            ) {
                showMessage("Grant Phone permission first using the button above.")
                requestAllPermissions()
                return@setOnClickListener
            }
            val sims = SimMonitor.authorizeCurrentSims(this)
            if (sims.isEmpty()) {
                showMessage("No active SIM detected to authorize.")
            } else {
                showMessage("Authorized ${sims.size} active SIM(s) for swap detection.")
            }
            updateStatus()
        }

        findViewById<MaterialButton>(R.id.btnBatteryOpt).setOnClickListener {
            openBatteryOptimizationSettings()
        }

        findViewById<MaterialButton>(R.id.btnCopyAdb).setOnClickListener {
            copyAdbCommandToClipboard()
        }

        findViewById<MaterialButton>(R.id.btnCopyAdbHelp).setOnClickListener {
            copyAdbCommandToClipboard()
        }

        btnToggleHelp.setOnClickListener {
            val isVisible = helpContentContainer.visibility == View.VISIBLE
            helpContentContainer.visibility = if (isVisible) View.GONE else View.VISIBLE
            btnToggleHelp.text = if (isVisible) "Show Guide" else "Hide Guide"
        }

        findViewById<MaterialButton>(R.id.btnSave).setOnClickListener {
            val lockKey = etLockKeyword.text?.toString().orEmpty()
            val alarmKey = etAlarmKeyword.text?.toString().orEmpty()
            val stopKey = etStopKeyword.text?.toString().orEmpty()
            val trustedNumber = etTrustedNumber.text?.toString().orEmpty()
            val trustedNumber2 = etTrustedNumber2.text?.toString().orEmpty()
            val recoveryMsg = etRecoveryMessage.text?.toString().orEmpty()

            val validationError = CommandValidator.validateKeywords(lockKey, alarmKey, stopKey)
            if (validationError != null) {
                showMessage(validationError)
                return@setOnClickListener
            }

            Prefs.saveAll(
                context = this,
                lockKeyword = lockKey,
                alarmKeyword = alarmKey,
                stopKeyword = stopKey,
                recoveryMsg = recoveryMsg,
                trustedNumber = trustedNumber,
                trustedNumber2 = trustedNumber2
            )

            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE)
                == PackageManager.PERMISSION_GRANTED && !Prefs.isSimProtectionArmed(this)
            ) {
                SimMonitor.authorizeCurrentSims(this)
                updateStatus()
            }

            showMessage("Settings Saved")
        }

        findViewById<MaterialButton>(R.id.btnChooseSound).setOnClickListener {
            showSirenSoundDialog()
        }

        findViewById<MaterialButton>(R.id.btnTestAlarm).setOnClickListener {
            Prefs.setAlarmActive(this, true)
            val alarmIntent = Intent(this, AlarmService::class.java).apply {
                action = AlarmService.ACTION_START_ALARM
            }
            ContextCompat.startForegroundService(this, alarmIntent)
        }

        findViewById<MaterialButton>(R.id.btnStopAll).setOnClickListener {
            Prefs.setAlarmActive(this, false)
            Prefs.setTrackingActive(this, false)
            Prefs.setPreferredSubId(this, SubscriptionManager.INVALID_SUBSCRIPTION_ID)
            Prefs.clearPendingSimAlert(this)
            Prefs.clearReplyNumbers(this)
            AlarmController.stopAlarm()
            stopService(Intent(this, AlarmService::class.java))
            stopService(Intent(this, TrackingService::class.java))
            showMessage("Alarm & Tracking Stopped")
        }

        btnCheckUpdates.setOnClickListener {
            runUpdateCheck(manual = true)
        }

        maybeAutoCheckUpdates()
    }

    override fun onResume() {
        super.onResume()
        updateStatus()
    }

    private fun requestAllPermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.SEND_SMS,
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.READ_PHONE_STATE
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    private fun updateStatus() {
        val smsOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED
        val locOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val bgLocOk = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        val gpsAlwaysOk = locOk && bgLocOk
        val secureOk = ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
        val phoneOk = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val simArmed = Prefs.isSimProtectionArmed(this)
        val simCount = Prefs.getAuthorizedSimIds(this).size
        val simOk = phoneOk && simArmed

        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        val adminOk = dpm.isAdminActive(ComponentName(this, AntiTheftDeviceAdmin::class.java))
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        val batteryOk = pm.isIgnoringBatteryOptimizations(packageName)

        bindStatusBadge(badgeSms, smsOk, "READY", "MISSING")
        bindStatusBadge(badgeLocation, gpsAlwaysOk, "READY", "NEED ALWAYS")
        bindStatusBadge(badgeAdmin, adminOk, "ACTIVE", "INACTIVE")
        bindStatusBadge(badgeSecure, secureOk, "GRANTED", "PENDING")
        bindStatusBadge(
            badgeSim,
            simOk,
            "ARMED",
            if (!phoneOk) "MISSING" else "UNARMED"
        )
        bindStatusBadge(badgeBattery, batteryOk, "UNRESTRICTED", "OPTIMIZED")
        tvSimStatus.text = when {
            !phoneOk -> "Requires Phone permission & SIM auth"
            simArmed -> "$simCount SIM(s) authorized for swap detection"
            else -> "Tap 'Authorize Current SIM(s)' below"
        }

        tvAlarmSoundLabel.text = Prefs.getAlarmSoundLabel(this)
        tvAppVersion.text = "Installed: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        adbHintCard.visibility = if (secureOk) View.GONE else View.VISIBLE

        val readyCount = listOf(smsOk, gpsAlwaysOk, adminOk, secureOk, simOk, batteryOk).count { it }
        val allReady = readyCount == 6
        tvOverallStatus.text = if (allReady) {
            "6/6 Protections Active"
        } else {
            "Setup Incomplete ($readyCount/6 Ready)"
        }
        val pillBg = ContextCompat.getColor(
            this,
            if (allReady) R.color.hero_pill_ok_bg else R.color.hero_pill_warn_bg
        )
        val pillText = ContextCompat.getColor(
            this,
            if (allReady) R.color.hero_pill_ok_text else R.color.hero_pill_warn_text
        )
        ViewCompat.setBackgroundTintList(tvOverallStatus, ColorStateList.valueOf(pillBg))
        tvOverallStatus.setTextColor(pillText)
    }

    private fun bindStatusBadge(
        badge: TextView,
        isReady: Boolean,
        readyLabel: String,
        pendingLabel: String
    ) {
        badge.text = if (isReady) readyLabel else pendingLabel
        val bgColor = ContextCompat.getColor(
            this,
            if (isReady) R.color.status_ok_bg else R.color.status_warn_bg
        )
        val textColor = ContextCompat.getColor(
            this,
            if (isReady) R.color.status_ok_text else R.color.status_warn_text
        )
        ViewCompat.setBackgroundTintList(badge, ColorStateList.valueOf(bgColor))
        badge.setTextColor(textColor)
    }

    private fun copyAdbCommandToClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ADB Command", ADB_GRANT_CMD))
        showMessage("ADB command copied to clipboard")
    }

    private fun openBatteryOptimizationSettings() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            showMessage("Battery is already set to Unrestricted.")
            return
        }
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                showMessage("Open App Info -> Battery -> Unrestricted manually.")
            }
        }
    }

    private fun showSirenSoundDialog() {
        val options = arrayOf(
            "Pick Phone Alarm / Ringtone",
            "Import Audio File (MP3 / WAV)",
            "Reset to System Default"
        )
        MaterialAlertDialogBuilder(this)
            .setTitle("Siren Audio (This App Only)")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> launchRingtonePicker()
                    1 -> audioFilePickerLauncher.launch(arrayOf("audio/*"))
                    2 -> {
                        deleteCustomAlarmFile()
                        Prefs.setAlarmSound(this, null, "System Default Alarm")
                        tvAlarmSoundLabel.text = Prefs.getAlarmSoundLabel(this)
                        showMessage("Reset siren to system default")
                    }
                }
            }
            .show()
    }

    private fun launchRingtonePicker() {
        val existingUri = Prefs.getAlarmSoundUri(this)?.let {
            try {
                Uri.parse(it)
            } catch (_: Exception) {
                null
            }
        }
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Anti-Theft Siren")
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, existingUri)
        }
        ringtonePickerLauncher.launch(intent)
    }

    private fun customAlarmFile(): File {
        val dpDir = createDeviceProtectedStorageContext().filesDir
        return File(dpDir, "custom_alarm_sound")
    }

    private fun deleteCustomAlarmFile() {
        try {
            val file = customAlarmFile()
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

    private fun importCustomAudioFile(sourceUri: Uri) {
        val destFile = customAlarmFile()
        val tempFile = File(destFile.parentFile, "custom_alarm_sound.tmp")
        try {
            contentResolver.openInputStream(sourceUri)?.use { input ->
                tempFile.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var totalBytes = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        totalBytes += read
                        if (totalBytes > MAX_AUDIO_BYTES) {
                            throw IllegalArgumentException("Audio file must be 20 MB or smaller.")
                        }
                        output.write(buffer, 0, read)
                    }
                }
            } ?: throw IllegalStateException("Could not read selected file.")

            // Verify MediaPlayer can decode the imported file before committing it
            val probe = MediaPlayer()
            try {
                probe.setDataSource(tempFile.absolutePath)
                probe.prepare()
            } finally {
                probe.release()
            }

            if (destFile.exists()) destFile.delete()
            tempFile.renameTo(destFile)

            val label = queryDisplayName(sourceUri) ?: "Custom Audio File"
            Prefs.setAlarmSound(this, Uri.fromFile(destFile).toString(), label)
            tvAlarmSoundLabel.text = label
            showMessage("Siren sound set: $label")
        } catch (e: Exception) {
            tempFile.delete()
            showMessage(e.message ?: "Unsupported audio file.")
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
        } catch (_: Exception) {
            null
        }
    }

    private fun maybeAutoCheckUpdates() {
        val manifestUrl = BuildConfig.UPDATE_MANIFEST_URL.trim()
        if (manifestUrl.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        if (!UpdateChecker.shouldAutoCheck(nowMs, Prefs.getLastUpdateCheckMs(this))) return
        runUpdateCheck(manual = false)
    }

    private fun runUpdateCheck(manual: Boolean) {
        val manifestUrl = BuildConfig.UPDATE_MANIFEST_URL.trim()
        if (manifestUrl.isEmpty()) {
            if (manual) {
                showMessage("No update repository URL is configured yet.")
            }
            return
        }

        if (manual) {
            btnCheckUpdates.isEnabled = false
            btnCheckUpdates.text = "Checking..."
        }

        UpdateChecker.checkForUpdate(manifestUrl, BuildConfig.VERSION_CODE) { result ->
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (manual) {
                    btnCheckUpdates.isEnabled = true
                    btnCheckUpdates.text = "Check for Updates"
                }

                result.onSuccess { info ->
                    Prefs.setLastUpdateCheckMs(this, System.currentTimeMillis())
                    if (info == null) {
                        if (manual) {
                            showMessage("You're on the latest version (v${BuildConfig.VERSION_NAME}).")
                        }
                        return@onSuccess
                    }
                    if (!manual && info.versionCode == Prefs.getIgnoredUpdateVersion(this)) {
                        return@onSuccess
                    }
                    showUpdateDialog(info)
                }.onFailure {
                    if (manual) {
                        showMessage("Could not check for updates. Check your internet connection.")
                    }
                }
            }
        }
    }

    private fun showUpdateDialog(info: UpdateInfo) {
        val notes = info.changelog.ifBlank {
            "A new version (v${info.versionName}, Build ${info.versionCode}) is available."
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Update Available: v${info.versionName}")
            .setMessage(notes)
            .setPositiveButton("Download Update") { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.apkUrl)))
                } catch (_: Exception) {
                    showMessage("No browser found to open update link.")
                }
            }
            .setNegativeButton("Skip Version") { _, _ ->
                Prefs.setIgnoredUpdateVersion(this, info.versionCode)
                showMessage("Skipped v${info.versionName} for auto-checks.")
            }
            .setNeutralButton("Later", null)
            .show()
    }

    private fun showMessage(text: String) {
        Snackbar.make(rootView, text, Snackbar.LENGTH_SHORT).show()
    }

    companion object {
        private const val MAX_AUDIO_BYTES = 20L * 1024L * 1024L
        private const val ADB_GRANT_CMD =
            "adb shell pm grant com.sonar.antitheft android.permission.WRITE_SECURE_SETTINGS"
    }
}
