# AntiTheft Guard (`com.sonar.antitheft`)

**AntiTheft Guard** (UI header: *Anti-Theft SMS Automation*) is a lightweight, offline-capable Android anti-theft utility written in Kotlin. It listens for configurable SMS command keywords to remotely lock the device screen, turn on mobile data and high-accuracy location (when granted `WRITE_SECURE_SETTINGS` via ADB), trigger a maximum-volume looping siren alarm, display a persistent lock-screen recovery message, and periodically send GPS/network coordinates back to the sender via SMS.

---

## Table of Contents
1. [Core Capabilities](#core-capabilities)
2. [Tech Stack & Build Configuration](#tech-stack--build-configuration)
3. [Project Structure](#project-structure)
4. [Architecture & Runtime Flow](#architecture--runtime-flow)
5. [Component Reference](#component-reference)
6. [SMS Commands & Preferences](#sms-commands--preferences)
7. [Permissions & Device Setup (Including ADB)](#permissions--device-setup-including-adb)
8. [Building the App](#building-the-app)
9. [Technical Caveats & Future Update Guide](#technical-caveats--future-update-guide)

---

## Core Capabilities

- **Remote Lock & Live Location Tracking (`<lock_keyword>`)**:
  - Attempts to enable mobile data and high-accuracy location (`Settings.Global` / `Settings.Secure`).
  - Immediately locks the screen via Android Device Administrator (`DevicePolicyManager.lockNow()`).
  - Starts a foreground location service (`TrackingService`) that displays an ongoing public lock-screen recovery notification and replies to the command sender by SMS with a Google Maps link (`https://maps.google.com/?q=lat,lng`) after an initial 8-second delay and then every 60 seconds.
- **Remote Siren Alarm (`<alarm_keyword>`)**:
  - Attempts to enable mobile data and high-accuracy location.
  - Forces `STREAM_ALARM` to maximum volume, acquires a 15-minute `PARTIAL_WAKE_LOCK`, and loops the device's default alarm sound (falling back to default ringtone).
- **Remote & Local Stop (`<stop_keyword>` / `Stop All`)**:
  - Stops the siren alarm, releases the wake lock, cancels scheduled location SMS callbacks, removes location listener updates, and stops `TrackingService`.
- **Configurable Keywords & Recovery Message**:
  - Keywords default to empty (`""`) on a fresh install so remote SMS commands cannot trigger until you configure your own secret keywords and tap **Save Settings**. Values are stored in `Prefs` (`anti_theft_prefs`).
- **In-App Update Checker**:
  - Checks `version.json` from `https://raw.githubusercontent.com/LeoBenDavi/antitheft-releases/main/version.json` on launch (once every 24h) or via **Check for Updates**, opening the signed GitHub Release APK download in the browser.

---

## Tech Stack & Build Configuration

| Property | Value | Source |
| :--- | :--- | :--- |
| Root Project Name | `AntiTheft` | `settings.gradle.kts` |
| App Label | `AntiTheft Guard` | `app/src/main/AndroidManifest.xml` |
| Application ID / Namespace | `com.sonar.antitheft` | `app/build.gradle.kts` |
| Version | `versionCode = 2`, `versionName = "1.1"` | `app/build.gradle.kts` |
| SDK Levels | `minSdk = 26` (Android 8.0), `targetSdk = 34` (Android 14), `compileSdk = 34` | `app/build.gradle.kts` |
| Gradle Wrapper | `8.7` (`gradle-8.7-bin.zip`) | `gradle/wrapper/gradle-wrapper.properties` |
| Android Gradle Plugin | `8.5.2` | `build.gradle.kts` |
| Kotlin Android Plugin | `1.9.24` | `build.gradle.kts` |
| Java / Kotlin JVM Target | `17` | `app/build.gradle.kts` |
| UI Theme | `Theme.AntiTheft` (`Theme.Material3.DayNight.NoActionBar`) | `app/src/main/res/values/themes.xml` |

### Dependencies (`app/build.gradle.kts`)
- `androidx.core:core-ktx:1.13.1`
- `androidx.appcompat:appcompat:1.7.0`
- `com.google.android.material:material:1.12.0`

---

## Project Structure

```text
AntiTheft/
├── build.gradle.kts
├── settings.gradle.kts
├── gradle.properties
├── gradlew / gradlew.bat
├── gradle/wrapper/
│   ├── gradle-wrapper.jar
│   └── gradle-wrapper.properties
└── app/
    ├── build.gradle.kts
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/com/sonar/antitheft/
        │   ├── MainActivity.kt             # Setup UI, permission checks/prompts, keyword editor, test/stop controls
        │   ├── Prefs.kt                    # SharedPreferences wrapper for keywords and recovery message
        │   ├── SmsCommandReceiver.kt       # High-priority SMS_RECEIVED BroadcastReceiver & command router
        │   ├── TrackingService.kt          # Foreground location service, recovery notification & SMS loop
        │   ├── AlarmController.kt          # Singleton MediaPlayer + WakeLock alarm siren controller
        │   └── AntiTheftDeviceAdmin.kt     # DeviceAdminReceiver for force-lock capability
        └── res/
            ├── layout/activity_main.xml    # Material 3 card-based setup & testing UI
            ├── xml/device_admin_policies.xml # Declares <force-lock /> policy
            ├── values/
            │   ├── colors.xml              # Light mode palette tokens
            │   └── themes.xml              # Theme.AntiTheft (Material 3 DayNight.NoActionBar)
            ├── values-night/
            │   └── colors.xml              # Dark mode palette tokens
            ├── drawable/
            │   ├── bg_icon_badge.xml
            │   ├── bg_status_pill.xml
            │   ├── ic_adb.xml / ic_alarm.xml / ic_copy.xml / ic_lock.xml
            │   ├── ic_location.xml / ic_save.xml / ic_sms.xml / ic_stop.xml
            │   ├── ic_launcher_background.xml
            │   └── ic_launcher_foreground.xml
            └── mipmap-anydpi-v26/
                ├── ic_launcher.xml
                └── ic_launcher_round.xml
```

---

## Architecture & Runtime Flow

```mermaid
flowchart TD
    SMS["Incoming SMS (android.provider.Telephony.SMS_RECEIVED)"] --> RCV["SmsCommandReceiver.onReceive()"]
    RCV -->|"Matches stop_keyword (checked 1st)"| STOP["AlarmController.stopAlarm() + TrackingService (ACTION_STOP)"]
    RCV -->|"Matches lock_keyword (checked 2nd)"| LOCK1["enableDataAndLocation() via Settings.Global / Settings.Secure"]
    LOCK1 --> LOCK2["DevicePolicyManager.lockNow() via AntiTheftDeviceAdmin"]
    LOCK2 --> LOCK3["ContextCompat.startForegroundService(TrackingService + EXTRA_REPLY_NUMBER)"]
    LOCK3 --> NOTIF["Ongoing Public Notification (NOTIF_ID = 9001)"]
    LOCK3 --> GPS["LocationManager (GPS_PROVIDER + NETWORK_PROVIDER, 5s / 0m)"]
    LOCK3 --> LOOP["SMS Reply Loop (initial 8s delay, then every 60s)"]
    RCV -->|"Matches alarm_keyword (checked 3rd)"| ALM1["enableDataAndLocation()"]
    ALM1 --> ALM2["AlarmController.startAlarm() (Max STREAM_ALARM + MediaPlayer loop + 15m WakeLock)"]
```

---

## Component Reference

### 1. `MainActivity.kt` & `res/layout/activity_main.xml`
- **Hero Summary & Status Badges (`tvOverallStatus`, `badgeSms`, `badgeLocation`, `badgeAdmin`, `badgeSecure`)**: Refreshed in `onResume()` and after permission launcher results. Displays a live protection count (`4/4 Protections Active` vs. `Setup Incomplete`) and status pills for:
  - SMS Permissions (`RECEIVE_SMS` & `SEND_SMS`)
  - GPS Location (`ACCESS_FINE_LOCATION` & `ACCESS_BACKGROUND_LOCATION`)
  - Device Admin (`DevicePolicyManager.isAdminActive`)
  - ADB Secure Settings (`WRITE_SECURE_SETTINGS`) — when pending, shows `adbHintCard` with a one-tap `btnCopyAdb` copy button.
- **Permission Flow**:
  - `btnGrantPermissions` requests `RECEIVE_SMS`, `SEND_SMS`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, and on Android 13+ (`Build.VERSION_CODES.TIRAMISU`), `POST_NOTIFICATIONS`.
  - In the multi-permission callback, if `ACCESS_FINE_LOCATION` is granted and `ACCESS_BACKGROUND_LOCATION` is not yet granted, `bgLocationLauncher` prompts separately for `ACCESS_BACKGROUND_LOCATION`.
- **Device Admin Activation**:
  - `btnEnableAdmin` launches `DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN` for `AntiTheftDeviceAdmin`.
- **Settings & Local Testing**:
  - Loads and saves `etLockKeyword`, `etAlarmKeyword`, `etStopKeyword`, and `etRecoveryMessage` via `Prefs`.
  - `btnTestAlarm` triggers `AlarmController.startAlarm(this)`.
  - `btnStopAll` calls `AlarmController.stopAlarm()` and sends `TrackingService.ACTION_STOP` via `startService`.

### 2. `Prefs.kt`
- Uses `SharedPreferences` file `"anti_theft_prefs"` (`Context.MODE_PRIVATE`).
- `Prefs.saveAll(...)` calls `.trim()` on all four strings and saves with `.apply()`.

### 3. `SmsCommandReceiver.kt`
- Registered in `AndroidManifest.xml` for `android.provider.Telephony.SMS_RECEIVED` with `android:priority="2147483647"` and `android:permission="android.permission.BROADCAST_SMS"`.
- Extracts messages using `Telephony.Sms.Intents.getMessagesFromIntent(intent)` and concatenates multipart `SmsMessage` bodies per `originatingAddress`.
- Evaluates `when` branches with `matchesExactCommand(body, keyword)` (requires a non-blank keyword and matches `body.trim().equals(keyword.trim(), ignoreCase = true)`):
  1. `stopKey` (checked first)
  2. `lockKey` (checked second)
  3. `alarmKey` (checked third)
- **`enableDataAndLocation(context)`**:
  - Writes `Settings.Global.putInt(contentResolver, "mobile_data", 1)`
  - Writes `Settings.Secure.putInt(contentResolver, Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_HIGH_ACCURACY)`
  - Catches `SecurityException` silently if `WRITE_SECURE_SETTINGS` has not been granted via ADB.
  - Called **before** `startForegroundService` on `lockKey` because Android 14 requires location/FGS preconditions to be ready before starting a `location` foreground service from the background.

### 4. `TrackingService.kt`
- Foreground `Service` (`android:exported="false"`, `android:foregroundServiceType="location"`).
- **Constants**:
  - `CHANNEL_ID = "anti_theft_channel"` (Channel Name: `"Anti-Theft Recovery Alert"`, `IMPORTANCE_HIGH`, `lockscreenVisibility = Notification.VISIBILITY_PUBLIC`)
  - `NOTIF_ID = 9001`
  - `ACTION_STOP = "com.sonar.antitheft.STOP_TRACKING"`
  - `EXTRA_REPLY_NUMBER = "reply_number"`
- **Notification**: Title `"HELP - LOST DEVICE"`, body from `Prefs.getRecoveryMessage(this)` with `BigTextStyle`, `PRIORITY_MAX`, `VISIBILITY_PUBLIC`, `setOngoing(true)`.
- **Foreground Start**: On Android 14+ (`Build.VERSION_CODES.UPSIDE_DOWN_CAKE`), passes `ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION`.
- **Location Updates**: When `!isTracking`, requests updates from both `LocationManager.GPS_PROVIDER` and `LocationManager.NETWORK_PROVIDER` (if enabled) every `5_000L` ms and `0f` meters on `Looper.getMainLooper()`.
- **SMS Reply Loop**:
  - First run executes `8_000L` ms after start to allow a quick initial fix, then repeats every `60_000L` ms via `Handler(Looper.getMainLooper())`.
  - Resolves location in priority order: `latestLocation ?: getLastKnownLocation(GPS_PROVIDER) ?: getLastKnownLocation(NETWORK_PROVIDER)`.
  - Sends via `getSystemService(SmsManager::class.java)`:
    - With fix: `"PHONE LOCATED (Acc: ${loc.accuracy.toInt()}m): https://maps.google.com/?q=${loc.latitude},${loc.longitude}"`
    - Without fix: `"Data & GPS turned ON. Acquiring satellite fix... will retry in 60s."`
- **Lifecycle**: Returns `START_STICKY` for tracking runs; on `ACTION_STOP`, cancels handler callbacks, removes location updates, calls `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()`, and returns `START_NOT_STICKY`.

### 5. `AlarmController.kt`
- Singleton `object` managing `MediaPlayer` and `PowerManager.WakeLock`.
- `startAlarm(context)`:
  - Sets `AudioManager.STREAM_ALARM` to `getStreamMaxVolume(AudioManager.STREAM_ALARM)`.
  - Returns early if `mediaPlayer?.isPlaying == true`.
  - Acquires a `PARTIAL_WAKE_LOCK` (`"AntiTheft::AlarmLock"`) with a `15 * 60 * 1000L` ms (15-minute) timeout.
  - Plays `RingtoneManager.getDefaultUri(TYPE_ALARM)` (fallback `TYPE_RINGTONE`) looping with `AudioAttributes.USAGE_ALARM` and `AudioAttributes.CONTENT_TYPE_SONIFICATION`.
- `stopAlarm()`:
  - Stops and releases `mediaPlayer` (nullifying the reference) and releases `wakeLock` if held.

### 6. `AntiTheftDeviceAdmin.kt` & `res/xml/device_admin_policies.xml`
- Extends `DeviceAdminReceiver`, declares `<force-lock />` in `device_admin_policies.xml`, and shows a toast (`"Anti-Theft Lock Enabled"`) in `onEnabled()`.

---

## SMS Commands & Preferences

All keywords are matched against the entire trimmed SMS body (`body.trim().equals(keyword.trim(), ignoreCase = true)`, ignoring blank keywords) and stored in `SharedPreferences` (`"anti_theft_prefs"`).

| Command Purpose | `Prefs` Key | Default Value | Side Effects |
| :--- | :--- | :--- | :--- |
| Stop alarm & tracking | `stop_keyword` | `""` (must be set in app) | Calls `AlarmController.stopAlarm()`, stops `AlarmService` & `TrackingService`, and replies confirmation SMS. |
| Lock & track device | `lock_keyword` | `""` (must be set in app) | Enables Data & GPS (if `WRITE_SECURE_SETTINGS` granted), locks screen (`dpm.lockNow()`), starts `TrackingService` with recovery notification + 60s GPS SMS replies to sender. |
| Sound siren alarm | `alarm_keyword` | `""` (must be set in app) | Enables Data & GPS (if `WRITE_SECURE_SETTINGS` granted) and starts looping max-volume alarm via `AlarmService`. |
| Lock-screen text | `recovery_msg` | `HELP! This phone is lost/stolen. Please call the owner immediately.` | Shown in the ongoing public notification (`NOTIF_ID = 9001`) while `TrackingService` is running. |

---

## Permissions & Device Setup (Including ADB)

### Manifest Permissions (`AndroidManifest.xml`)
- **Telephony feature**: `android.hardware.telephony` (`required="false"`)
- **SMS**: `RECEIVE_SMS`, `SEND_SMS`
- **Location**: `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`
- **Foreground Service & Notifications**: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_LOCATION`, `POST_NOTIFICATIONS`
- **Device & Audio**: `WAKE_LOCK`, `MODIFY_AUDIO_SETTINGS`
- **Protected System Settings**: `WRITE_SECURE_SETTINGS`

### Required Device Setup Steps
1. Open **AntiTheft Guard** and tap **1. Grant SMS, Location & Notification Permissions**; choose **"Allow all the time"** for Location when prompted for background location.
2. Tap **2. Activate Device Admin (Screen Lock)** and activate the Device Admin prompt.
3. Connect the device via USB/wireless debugging and grant `WRITE_SECURE_SETTINGS` via ADB so the app can toggle mobile data and GPS mode on receipt of an SMS:
   ```bash
   adb shell pm grant com.sonar.antitheft android.permission.WRITE_SECURE_SETTINGS
   ```
4. Customize keywords and the recovery message if desired, then tap **Save Settings**.

---

## Building the App

There is no `local.properties` file checked into the workspace, so ensure `ANDROID_HOME` is set (on this machine the Android SDK is installed at `/usr/local/share/android-commandlinetools`) or define `sdk.dir` in `local.properties`.

From the repository root:

```bash
ANDROID_HOME=/path/to/android-sdk ./gradlew testDebugUnitTest assembleRelease
```

The signed release APK is generated at:
`app/build/outputs/apk/release/app-release.apk`

Install directly onto a connected device via ADB:
```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

---

## Technical Caveats & Future Update Guide

Keep these verified behaviors and constraints in mind when planning future updates:

1. **No Sender Authentication / Allowlist**:
   `SmsCommandReceiver` currently processes commands from **any** originating phone number (`sms.originatingAddress`) if the entire trimmed SMS body matches a configured keyword. Adding a trusted sender list or PIN validation should be a top priority if unauthorized triggering is a concern.
2. **Exact Whole-Message Matching & Blank-Keyword Guard**:
   `SmsCommandReceiver` concatenates multipart SMS parts per sender and requires an exact trimmed match (`equals(..., ignoreCase = true)`) with a non-blank keyword so casual texts containing part of a keyword do not accidentally trigger. Keep the three keywords distinct.
3. **`TrackingService` `START_STICKY` vs. In-Memory `replyNumber`**:
   `TrackingService` stores `replyNumber` only in an instance field and returns `START_STICKY`. If Android kills and restarts the service with a `null` `Intent`, `replyNumber` becomes `null` and `sendCurrentLocationSms()` returns early without sending updates. Persisting `replyNumber` and active tracking state in `Prefs` would make restarts resilient.
4. **Android 14+ Foreground Service Preconditions**:
   `TrackingService` declares `foregroundServiceType="location"`. `SmsCommandReceiver` deliberately calls `enableDataAndLocation()` before `ContextCompat.startForegroundService()` and relies on `ACCESS_BACKGROUND_LOCATION` (and/or Device Admin status) to start a location FGS from the background. Preserve this ordering when refactoring `SmsCommandReceiver`.
5. **`SmsManager` Lookup on Android 8–11 (`minSdk = 26`)**:
   `TrackingService.sendCurrentLocationSms()` uses `getSystemService(SmsManager::class.java)`, which is supported on Android 12+ (API 31+) and can return `null` on API 26–30 devices. Future compatibility updates should add a `Build.VERSION.SDK_INT >= Build.VERSION_CODES.S` branch falling back to `SmsManager.getDefault()`.
6. **Alarm Playback from Background Receiver**:
   `SmsCommandReceiver` calls `AlarmController.startAlarm(context)` directly without starting a foreground service. On stricter OEM ROMs or newer Android versions, long-running background `MediaPlayer` playback may be throttled or killed unless hosted inside a foreground service (e.g., `mediaPlayback` FGS) or paired with `TrackingService`.
7. **`WRITE_SECURE_SETTINGS` OS & OEM Variance**:
   `Settings.Secure.LOCATION_MODE` is deprecated on newer Android releases and some OEM skins restrict toggling `mobile_data` or location settings even with `WRITE_SECURE_SETTINGS` granted. Always verify on target devices/OS versions when modifying `enableDataAndLocation()`.
8. **Unit Tests**:
   JVM unit tests live in `app/src/test/java/com/sonar/antitheft/` (`CommandAndValidationTest`, `SimMonitorTest`, `UpdateCheckerTest`). Run `./gradlew testDebugUnitTest` when modifying command parsing, SIM detection, or update-check logic.
