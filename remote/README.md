# CleanYourTV Remote

A minimalist, local-first **Android TV Control Panel & ADB Remote** built for macOS (and accessible from your phone on the same Wi-Fi), designed for **Lumio Vision 9 (Android 14 / Google TV)** running the **CleanYourTV** launcher (`com.gathin.tvhome`).

Zero build steps, zero third-party dependencies — just Python 3 + local `adb`.

## Features

- **Connection & Health Bar:** Auto-detects local `adb`, remembers your last used `IP:Port` locally (`.state.json`, ignored by git), shows live connection state, TV model, Android/SDK version, and both your `.local` Bonjour hostname URL and LAN IP URL.
- **24/7 Auto-Reconnect & Bonjour Port Discovery:** Automatically reconnects if ADB drops after TV sleep/reboot — checking your saved `IP:Port`, fallback `:5555`, and Android 11–14 Wireless Debugging mDNS (`_adb-tls-connect._tcp`) so rotated ports reconnect silently.
- **Mobile-Ready Tactile Remote Pad (No Zoom, No Side-Scroll):** Circular metallic D-Pad (`Up / Down / Left / Right / OK`), `Back`, `Home`, `Menu`, `Settings`, `Prev / Play-Pause / Next`, `Volume Up / Down / Mute`, `Power/Sleep` (with automatic **Wake-on-LAN** magic packet broadcast when the TV is asleep/offline), plus Mac keyboard shortcuts (`Arrows`, `Enter`, `Esc`, `H`, `Space`, `[`/`]`, `+`/`-`, `M`). Built with `touch-action: manipulation`, instant `touchend` dispatch, `16px` mobile inputs, and zero horizontal overflow on iPhone/Android screens.
- **Want Zero-Mac 24/7 Hosting?** The main **[Liquid Glass TV Launcher](../README.md)** APK also embeds this remote directly inside the TV itself at `http://<TV_IP>:8765`, so friends on your home Wi-Fi can control the TV even when your laptop is asleep or away.
- **Quick Text Input:** Type or paste search queries straight into TV search bars (`adb shell input text`), with `Send`, `Send + Enter`, and `Backspace`.
- **Dynamic Quick App Switcher:** One-tap launch for Dock Apps (YouTube, Netflix, Prime Video, Apple TV, AirPlay Server, Surfshark, JioHotstar) and Extra Apps (SmartTube, Stock YouTube, VLC, Airtel Xstream, SonyLIV) — dynamically resolved against `pm list packages -e` so nothing fails silently.
- **Screenshot Grabber:** Captures the TV screen via `adb exec-out screencap -p`, previews it immediately in the UI, and saves a timestamped PNG to `~/Downloads`.
- **CleanYourTV Maintenance (Safe by Default):** Checks whether `com.gathin.tvhome` is active as default Home, flags OTA hijackers (`launcherx` / `setupwraith`), and re-applies CleanYourTV behind an explicit confirmation modal (with automatic Wi-Fi ownership safety check before disabling `setupwraith`, and zero `pm uninstall` commands).

## Requirements

- macOS (or Linux) with **Python 3** (pre-installed on macOS)
- **ADB** (`brew install android-platform-tools`)
- TV connected to the same Wi-Fi with **USB / Wireless debugging** enabled

## Quick Start

From the repository root:
```bash
python3 remote/server.py
```

Then open:
- **On your Mac:** `http://localhost:8765`
- **On your phone / home Wi-Fi devices:** `http://<Your-Mac-Name>.local:8765` or `http://<YOUR_MAC_LAN_IP>:8765` (printed in the terminal and header bar — works great when added to your phone's Home Screen)

Custom port:
```bash
PORT=9000 python3 remote/server.py
```

## Always-On Home Network Service (macOS)

Keep the remote reachable across all devices on your home Wi-Fi at all times (auto-starts at login and auto-restarts on exit):

```bash
./remote/install-service.sh
```

To remove the background service later:
```bash
./remote/uninstall-service.sh
```

## Safety

- Local network only — no cloud servers, no telemetry, no analytics.
- Last-used TV IP is stored only in `.state.json` (excluded in `.gitignore`).
- Never runs destructive `pm uninstall` commands.
