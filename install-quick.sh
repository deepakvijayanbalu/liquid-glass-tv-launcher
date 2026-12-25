#!/usr/bin/env bash
# One-command installer for Liquid Glass TV Launcher on any Android TV / Google TV over ADB.
# Usage:
#   TV_HOST=192.168.1.50:5555 bash install-quick.sh
#   TV_HOST=192.168.1.50:5555 THEME=themes/liquid-glass-crimson bash install-quick.sh
set -euo pipefail

if [ -z "${TV_HOST:-}" ]; then
  echo "Usage: TV_HOST=<TV_IP>:<PORT> bash install-quick.sh"
  echo "Example: TV_HOST=192.168.1.50:5555 bash install-quick.sh"
  exit 1
fi

ROOT="$(cd "$(dirname "$0")" && pwd)"
APK="${APK:-$ROOT/releases/LiquidGlassTV-v1.1.apk}"
[ -f "$APK" ] || APK="$ROOT/releases/LiquidGlassTV-v1.0.apk"
THEME="${THEME:-$ROOT/themes/liquid-glass-crimson}"
ADB="${TV_ADB_BINARY:-$(command -v adb || true)}"

if [ -z "$ADB" ]; then
  echo "Error: adb not found. Install Android Platform-Tools first (e.g. brew install android-platform-tools)."
  exit 1
fi

if [ ! -f "$APK" ]; then
  echo "Error: APK not found at $APK. Build it with ./gradlew assembleRelease in launcher/."
  exit 1
fi

echo "==> Connecting to $TV_HOST..."
"$ADB" connect "$TV_HOST"

echo "==> Installing Liquid Glass TV Launcher..."
"$ADB" -s "$TV_HOST" push "$APK" /data/local/tmp/liquid-glass-tv.apk
"$ADB" -s "$TV_HOST" shell "pm install -r /data/local/tmp/liquid-glass-tv.apk && rm -f /data/local/tmp/liquid-glass-tv.apk"

echo "==> Granting launcher permissions (Settings restore, Bluetooth Audio battery, Now Playing listener)..."
"$ADB" -s "$TV_HOST" shell "pm grant com.gathin.tvhome android.permission.WRITE_SECURE_SETTINGS 2>/dev/null || true"
"$ADB" -s "$TV_HOST" shell "pm grant com.gathin.tvhome android.permission.BLUETOOTH_CONNECT 2>/dev/null || true"
"$ADB" -s "$TV_HOST" shell "cmd notification allow_listener com.gathin.tvhome/.GuardRevival 2>/dev/null || true"

echo "==> Enabling remote key helper (HomeKeyService) & standby whitelist for 24/7 On-TV Web Remote..."
"$ADB" -s "$TV_HOST" shell "settings put secure enabled_accessibility_services com.gathin.tvhome/.HomeKeyService; settings put secure accessibility_enabled 1; dumpsys deviceidle whitelist +com.gathin.tvhome 2>/dev/null || true; cmd appops set com.gathin.tvhome RUN_IN_BACKGROUND allow 2>/dev/null || true; cmd appops set com.gathin.tvhome RUN_ANY_IN_BACKGROUND allow 2>/dev/null || true; settings put global low_power_standby_enabled 0 2>/dev/null || true"

if [ -d "$THEME" ] && [ -f "$THEME/config.json" ]; then
  echo "==> Pushing theme: $THEME"
  "$ADB" -s "$TV_HOST" push "$THEME/config.json" /data/local/tmp/cyt-config.json
  "$ADB" -s "$TV_HOST" shell "mkdir -p /sdcard/Android/data/com.gathin.tvhome/files 2>/dev/null || true; rm -f /sdcard/Android/data/com.gathin.tvhome/files/config.json 2>/dev/null; content write --uri content://com.gathin.tvhome.theme/config.json < /data/local/tmp/cyt-config.json || cp /data/local/tmp/cyt-config.json /sdcard/Android/data/com.gathin.tvhome/files/config.json; rm -f /data/local/tmp/cyt-config.json"
  if [ -d "$THEME/wallpapers" ]; then
    for img in "$THEME"/wallpapers/*.jpg "$THEME"/wallpapers/*.jpeg "$THEME"/wallpapers/*.png "$THEME"/wallpapers/*.webp; do
      [ -f "$img" ] || continue
      name="$(basename "$img")"
      echo "    -> Pushing wallpaper: $name"
      "$ADB" -s "$TV_HOST" push "$img" "/data/local/tmp/cyt-wp-$name"
      "$ADB" -s "$TV_HOST" shell "content write --uri content://com.gathin.tvhome.theme/wallpapers/$name < /data/local/tmp/cyt-wp-$name || (mkdir -p /sdcard/Android/data/com.gathin.tvhome/files/wallpapers && cp /data/local/tmp/cyt-wp-$name /sdcard/Android/data/com.gathin.tvhome/files/wallpapers/$name); rm -f /data/local/tmp/cyt-wp-$name"
    done
  fi
fi

echo "==> Launching Liquid Glass TV Home..."
"$ADB" -s "$TV_HOST" shell "am start -a android.intent.action.MAIN -c android.intent.category.HOME com.gathin.tvhome/.MainActivity"

echo ""
echo "Done! See SETUP_OTHER_TVS.md to set it as your default launcher or remap your remote's buttons."
