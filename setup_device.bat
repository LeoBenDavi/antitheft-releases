@echo off
setlocal enabledelayedexpansion

set PKG=com.sonar.antitheft
set APK_PATH=%~1

if "%APK_PATH%"=="" (
    if exist "app-release.apk" (
        set APK_PATH=app-release.apk
    ) else if exist "app\build\outputs\apk\release\app-release.apk" (
        set APK_PATH=app\build\outputs\apk\release\app-release.apk
    ) else if exist "app-debug.apk" (
        set APK_PATH=app-debug.apk
    ) else if exist "app\build\outputs\apk\debug\app-debug.apk" (
        set APK_PATH=app\build\outputs\apk\debug\app-debug.apk
    )
)

if "%APK_PATH%"=="" (
    echo Error: No APK found. Pass the APK path as an argument.
    exit /b 1
)

if not exist "%APK_PATH%" (
    echo Error: APK not found at %APK_PATH%
    exit /b 1
)

echo Installing %APK_PATH%...
adb install -r "%APK_PATH%"
if errorlevel 1 (
    echo.
    echo Install failed. If switching between debug and release APKs, uninstall the existing app first.
    exit /b 1
)

echo Granting runtime and protected permissions...
for %%P in (
    android.permission.RECEIVE_SMS
    android.permission.SEND_SMS
    android.permission.ACCESS_FINE_LOCATION
    android.permission.ACCESS_COARSE_LOCATION
    android.permission.ACCESS_BACKGROUND_LOCATION
    android.permission.READ_PHONE_STATE
    android.permission.POST_NOTIFICATIONS
    android.permission.WRITE_SECURE_SETTINGS
) do (
    adb shell pm grant %PKG% %%P 2>nul
)

echo Exempting %PKG% from battery optimization...
adb shell dumpsys deviceidle whitelist +%PKG% >nul 2>&1

echo.
echo Setup complete on device! Remaining steps on the phone:
echo   1. Open AntiTheft Guard -^> tap "Activate Device Admin (Screen Lock)".
echo   2. Change the default SMS keywords (so other users cannot trigger your phone).
echo   3. Enter Emergency Backup Number 1 ^& 2, tap "Save Settings", and tap "Authorize Current SIM(s)".
