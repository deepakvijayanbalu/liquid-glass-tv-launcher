# Setup Guide — Installing on Any Android TV / Google TV

This guide walks you through installing **Liquid Glass TV Launcher** on **any** Android TV or Google TV device (Nvidia Shield, Sony BRAVIA, TCL, Hisense, Xiaomi, Chromecast with Google TV, Onn 4K, Lumio / KTC, etc.), customizing wallpapers and dock apps, remapping remote buttons, and reverting back to stock at any time.

---

## 1. Prerequisites

On your computer (Mac, Windows, or Linux), install **ADB** (`Android Debug Bridge`):
- **macOS:** `brew install android-platform-tools`
- **Ubuntu / Debian:** `sudo apt install adb`
- **Windows:** Download [Android SDK Platform-Tools](https://developer.android.com/tools/releases/platform-tools) and unzip it.

On your TV:
1. Open **Settings → System → About** (or **Device Preferences → About**).
2. Click **Android TV OS build** 7 times until *"You are now a developer"* appears.
3. Go back to **Developer options** and enable **USB debugging** (and **Wireless debugging** if shown on Android 11+).
4. Find your TV's IP address under **Settings → Network & Internet → Wi-Fi** (e.g. `192.168.1.50`).

Connect over ADB:
```bash
# Standard port 5555:
adb connect 192.168.1.50:5555

# On Android 11+ Wireless debugging with a random port (e.g. 38421):
adb pair 192.168.1.50:<PAIRING_PORT>   # enter 6-digit pairing code shown on TV
adb connect 192.168.1.50:<CONNECT_PORT>
```

---

## 2. Install the Launcher & Permissions

### Option A — One-command install (macOS / Linux)
```bash
TV_HOST=192.168.1.50:5555 bash install-quick.sh
```

### Option B — Manual commands (any OS, including Windows)
```bash
# 1. Install prebuilt APK
adb -s 192.168.1.50:5555 install -r releases/LiquidGlassTV-v1.1.apk

# 2. Grant optional permissions for live features
adb -s 192.168.1.50:5555 shell pm grant com.gathin.tvhome android.permission.WRITE_SECURE_SETTINGS
adb -s 192.168.1.50:5555 shell pm grant com.gathin.tvhome android.permission.BLUETOOTH_CONNECT
adb -s 192.168.1.50:5555 shell cmd notification allow_listener com.gathin.tvhome/.GuardRevival

# 3. Enable the remote key helper (for Hold-Home quick panel, Settings button, Sleep Timer standby)
adb -s 192.168.1.50:5555 shell settings put secure enabled_accessibility_services com.gathin.tvhome/.HomeKeyService
adb -s 192.168.1.50:5555 shell settings put secure accessibility_enabled 1

# 4. Launch it to test before disabling your stock launcher
adb -s 192.168.1.50:5555 shell am start -a android.intent.action.MAIN -c android.intent.category.HOME com.gathin.tvhome/.MainActivity
```

---

## 3. Set as Your Default Home Launcher (Safely!)

First test that the launcher opens and works cleanly on your TV. Then:

### Android TV (Nvidia Shield, older Sony/Mi Box/TCL)
Press the **Home** button on your remote — Android will ask which launcher to use. Pick **TV Home → Always**.

If your TV forces the stock launcher back (`com.google.android.tvlauncher` on Android TV or `com.google.android.apps.tv.launcherx` on Google TV):

```bash
# Classic Android TV:
adb -s 192.168.1.50:5555 shell pm disable-user --user 0 com.google.android.tvlauncher

# Google TV (Android 12/14):
# IMPORTANT: Check who owns your active Wi-Fi network BEFORE disabling setupwraith!
adb -s 192.168.1.50:5555 shell "dumpsys wifi | grep -oE 'Currently Connected: [a-z]*|cname=[^ ]*'"
```
> **CRITICAL GOOGLE TV WI-FI CHECK:** Look at the `cname=` next to `Currently Connected: true`.
> - If it says `android.uid.system` (or you are on Ethernet), it is safe to disable both `launcherx` and `setupwraith`:
>   ```bash
>   adb -s 192.168.1.50:5555 shell pm disable-user --user 0 com.google.android.apps.tv.launcherx
>   adb -s 192.168.1.50:5555 shell pm disable-user --user 0 com.google.android.tungsten.setupwraith
>   ```
> - If it says `com.google.android.tungsten.setupwraith`, **forget and rejoin your Wi-Fi in TV Settings first** so Android re-saves it under `android.uid.system`, then disable the two packages above.

---

## 4. Customize Dock Apps, Accent Color & 4K Wallpapers

Edit `themes/liquid-glass-crimson/config.json`:

1. **Find package names** of apps installed on your TV:
   ```bash
   adb -s 192.168.1.50:5555 shell pm list packages -3
   ```
2. **Set your top dock order** (`dock_apps`) and theme color (`hud_color`):
   ```json
   {
     "dock_apps": [
       "org.smarttube.stable",
       "com.netflix.ninja",
       "com.amazon.amazonvideo.livingroom",
       "com.apple.atve.androidtv.appletv",
       "in.startv.hotstar"
     ],
     "hud_color": "#E50914"
   }
   ```
3. **Add untouched 1080p/4K wallpapers** to `themes/liquid-glass-crimson/wallpapers/`:
   - Name them `01-main.jpg`, `02-alt.jpg`, etc. (letters, numbers, `-`, `_`, `.` only).
   - Adding 2 or more automatically enables the **Wallpaper Switcher** icon on the top-right bar — 1 click crossfades the wallpaper and auto-syncs the Liquid Glass UI color to the new image!
4. **Push your updated theme** with `install-quick.sh` (or `TV_HOST=192.168.1.50:5555 bash tools/theme.sh themes/liquid-glass-crimson`).

---

## 5. Remap Any TV Remote's Buttons (Settings, YouTube, Shortcut Keys)

Every TV brand sends different keycodes/scancodes for its remote buttons. To find yours in 5 seconds:

1. Press the remote button you want to remap (e.g., Settings or YouTube).
2. Run:
   ```bash
   adb -s 192.168.1.50:5555 shell "dumpsys activity broadcasts | grep -iB 1 -A 4 'GLOBAL_BUTTON' | head -n 30"
   ```
   Look for `keyCode=KEYCODE_...` and `scanCode=...` on the latest press!
   *(If a button isn't a global key, run `adb shell getevent -t`, press the button, and convert the hex code after `0001` to decimal.)*
3. Add it to `themes/liquid-glass-crimson/config.json`:
   ```json
   "settings_key_keycodes": [80, 83, 176],
   "app_keys": [
     "hold:KEYCODE_HOME:com.gathin.tvhome/.QuickSettingsActivity",
     "scan:424:org.smarttube.stable",
     "200:io.github.jqssun.airplay",
     "hold:200:com.surfshark.vpnclient.android"
   ]
   ```
   *(Replace `424` / `200` with your own remote's scancode/keycode. After editing `config.json`, push it and restart `HomeKeyService`.)*

---

## 6. Optional Companion Tweaks (Recommended)

### Background YouTube Playback on Home (SmartTube)
Stock YouTube TV stops playing when Home is pressed. For true background audio playback (which also lights up the **Now Playing pill**, **Sound-Reactive Edge Breathing**, and **Spinning Dark-Glass Vinyl** screensaver):
1. Install the official `armeabi-v7a` or `arm64-v8a` APK from [yuliskov/SmartTube Releases](https://github.com/yuliskov/SmartTube/releases) (`adb install SmartTube_stable_*.apk`).
2. Inside SmartTube: **Settings → Video player → Background playback → Audio only (behind Home)**.

### System-Wide Ad & Tracker Blocking (AdGuard Private DNS)
```bash
adb -s 192.168.1.50:5555 shell settings put global private_dns_mode hostname
adb -s 192.168.1.50:5555 shell settings put global private_dns_specifier dns.adguard-dns.com
```

### Snappier App Transitions (Keeping Smooth Launcher Springs)
```bash
adb -s 192.168.1.50:5555 shell settings put global window_animation_scale 0.75
adb -s 192.168.1.50:5555 shell settings put global transition_animation_scale 0.75
adb -s 192.168.1.50:5555 shell settings put global animator_duration_scale 1.0
```

### Disable Stock Ambient / Google Photos Screensaver
```bash
adb -s 192.168.1.50:5555 shell settings put secure screensaver_enabled 0
adb -s 192.168.1.50:5555 shell pm disable-user --user 0 com.google.android.apps.tv.dreamx
```

### Built-In 24/7 On-TV Phone Remote (`http://<TV_IP>:8765`)
Once `HomeKeyService` is enabled, your TV automatically hosts a dark-glass web remote at `http://<TV_IP>:8765` for anyone connected to the same home Wi-Fi (no Mac, PC, or phone app install needed):
1. Open `http://<TV_IP>:8765` on any phone/tablet/laptop on the same Wi-Fi (on iOS/Android, tap **Share → Add to Home Screen** for a full-screen remote app with zero rapid-tap zoom and zero horizontal scroll).
2. Volume, Mute, Live Now Playing + Prev/Play-Pause/Next, Home, Back, Power/Sleep, Settings, App Switcher, and Android 11+ Screenshots work immediately with zero extra setup.
3. **One-time Full In-App D-Pad setup:** Tap **`Enable Full In-App D-Pad`** in the top-right corner once and select **Always allow** on the TV dialog. This permanently authorizes local loopback ADB (`127.0.0.1:5555`) so D-Pad navigation and Quick Text Input work inside every third-party app (Netflix, Prime Video, SmartTube, Settings, etc.).
4. **Keep reachable during standby (recommended):** Exempt `com.gathin.tvhome` from Android Doze / Low Power Standby:
   ```bash
   adb -s 192.168.1.50:5555 shell dumpsys deviceidle whitelist +com.gathin.tvhome
   adb -s 192.168.1.50:5555 shell cmd appops set com.gathin.tvhome RUN_IN_BACKGROUND allow
   adb -s 192.168.1.50:5555 shell cmd appops set com.gathin.tvhome RUN_ANY_IN_BACKGROUND allow
   adb -s 192.168.1.50:5555 shell settings put global low_power_standby_enabled 0
   ```
   *(Note: If the TV enters full hardware deep power-off / Suspend-to-RAM where the TV's CPU shuts down, wake it once with the physical remote or Wake-on-LAN—the on-TV server comes straight back online automatically.)*
5. **Optional router tip:** Assign a static DHCP IP to your TV in your router settings so `http://<TV_IP>:8765` never changes.

### Interactive Now Playing Card on Home Screen
When SmartTube, Spotify, or YouTube Music plays in the background, a compact Liquid Glass **Now Playing** card appears at the top-left of your Home screen with live track title/artist and D-pad focusable **Previous (`⏮`)**, **Play/Pause (`⏸`/`▶`)**, and **Next (`⏭`)** buttons. Press **Up** from the top-left HUD row to control playback without reopening the app.

---

## 7. Revert Back to Stock TV (100% Reversible)

```bash
# Re-enable Google TV stock launcher (or com.google.android.tvlauncher on classic Android TV)
adb -s 192.168.1.50:5555 shell pm enable com.google.android.apps.tv.launcherx
adb -s 192.168.1.50:5555 shell pm enable com.google.android.tungsten.setupwraith

# Optional: reset Private DNS & animation speeds
adb -s 192.168.1.50:5555 shell settings put global private_dns_mode off
adb -s 192.168.1.50:5555 shell settings put global window_animation_scale 1.0
adb -s 192.168.1.50:5555 shell settings put global transition_animation_scale 1.0

# Optional: uninstall launcher
adb -s 192.168.1.50:5555 uninstall com.gathin.tvhome
```
