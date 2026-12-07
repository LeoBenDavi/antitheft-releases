#!/usr/bin/env bash
set -euo pipefail

PKG="com.sonar.antitheft"
ADB_BIN="${ADB_BIN:-$(command -v adb || echo /usr/local/share/android-commandlinetools/platform-tools/adb)}"

if [[ ! -x "$ADB_BIN" ]]; then
  echo "Error: adb not found. Set ADB_BIN or add platform-tools to PATH."
  exit 1
fi

if [[ $# -ge 1 ]]; then
  APK_PATH="$1"
else
  APK_PATH=""
  for candidate in \
    "app-release.apk" \
    "app/build/outputs/apk/release/app-release.apk" \
    "app-debug.apk" \
    "app/build/outputs/apk/debug/app-debug.apk"; do
    if [[ -f "$candidate" ]]; then
      APK_PATH="$candidate"
      break
    fi
  done
fi

if [[ -z "$APK_PATH" || ! -f "$APK_PATH" ]]; then
  echo "Error: No APK found. Build release/debug APK or pass the APK path as an argument."
  exit 1
fi

echo "==> Installing $APK_PATH ..."
if ! "$ADB_BIN" install -r "$APK_PATH"; then
  echo ""
  echo "Install failed. If switching between debug and release APKs, uninstall the existing app first."
  exit 1
fi

echo "==> Granting runtime & protected permissions..."
PERMS=(
  android.permission.RECEIVE_SMS
  android.permission.SEND_SMS
  android.permission.ACCESS_FINE_LOCATION
  android.permission.ACCESS_COARSE_LOCATION
  android.permission.ACCESS_BACKGROUND_LOCATION
  android.permission.READ_PHONE_STATE
  android.permission.POST_NOTIFICATIONS
  android.permission.WRITE_SECURE_SETTINGS
)

for perm in "${PERMS[@]}"; do
  "$ADB_BIN" shell pm grant "$PKG" "$perm" 2>/dev/null || true
done

echo "==> Exempting $PKG from Doze / battery optimization..."
"$ADB_BIN" shell dumpsys deviceidle whitelist +"$PKG" >/dev/null 2>&1 || true

echo ""
echo "Setup complete on device! Remaining steps on the phone:"
echo "  1. Open AntiTheft Guard -> tap 'Activate Device Admin (Screen Lock)'."
echo "  2. Change the default SMS keywords (so other users cannot trigger your phone)."
echo "  3. Enter Emergency Backup Number 1 & 2, tap 'Save Settings', and tap 'Authorize Current SIM(s)'."
