# Liquid Glass TV Launcher (Android TV / Google TV)

A custom, fluid **Liquid Glass** Android TV / Google TV launcher built on top of the open-source [CleanYourTV](https://github.com/Gathin23/cleanyourtv) project — redesigned for smooth 60fps tactile physics, zero ads, untouched 4K wallpapers, live media & weather intelligence, and full remote customization.

Works on **Android TV 9–14 & Google TV** (Nvidia Shield, Sony BRAVIA, TCL, Hisense, Xiaomi, Chromecast with Google TV, Lumio / KTC, Onn 4K, etc.).

---

## Features Included

### Tactile Focus & Motion Physics
- **Magnetic Focus Ribbon:** Dual leading & trailing springs stretch a single translucent liquid pill across tiles — leading edge arrives first, trailing edge snaps in ~60 ms later.
- **Velocity-Reactive "Molten Glass" Wake:** Zipping rapidly across rows heats up the focus rim and leaves a soft fading optical light trail over recently crossed tiles.
- **Directional Spotlight Sweep:** Tracks the exact D-pad arrow key pressed and sweeps a soft beam of light across the newly focused tile from that edge.
- **Neighbor Recoil Wave:** Adjacent horizontal tiles recoil slightly outward (`±5.5dp`) with a staggered spring settle when focus lands.
- **Row Horizon Fold:** Moving down to a new row folds upper rows backward in 3D perspective (`rotationX = 9°`) and dims them by 35%, keeping eye focus locked on the active row.
- **Hold-to-Peek Depth Peel → Wiggle Reorder:** Holding **OK** for `300 ms` peels the card back along the Y-axis to reveal a dark-glass stats panel behind it (slot, last opened, format tag); releasing snaps it shut cleanly. Holding past `900 ms` lifts the tile into wiggle & neighbor-parting reorder mode.
- **Rapid-Scroll Motion Strip:** Holding an arrow key collapses tile labels and tilts cards ~4° into the direction of travel, settling smoothly upright once scrolling slows.
- **Back-Button Rewind Zip:** Pressing **Back** after navigating through tiles rewinds focus along your exact visited path in a fast ~180 ms domino cascade.
- **Aperture Launch Iris + Refractive Shockwave:** Clicking an app expands a brand-tinted rounded mask straight out of that tile's exact corners along with a subtle glass shockwave ripple before launching.

### Living Widgets & Atmospheric Canvas
- **Floating Liquid Glass Clock & Calendar:** Frosted obsidian glass card in Space Grotesk with live seconds ribbon, day-of-week strip, and rock-solid fast-scroll recovery.
- **Live Local Weather + Weather-Reactive Particles:** Zero-API-key live temperature & condition (`EVENING · 26° CLEAR` via Open-Meteo) inside the Clock card, with subtle rain/snow/mist particles only when local weather matches.
- **Interactive "Now Playing" Glass Card:** Reads active `MediaSession` metadata (SmartTube, Spotify, YouTube Music, etc.) into a top-left Liquid Glass card with D-pad focusable **Previous (`⏮`)**, **Play/Pause (`⏸`/`▶`)**, and **Next (`⏭`)** buttons—control background playback directly from Home without reopening the app.
- **Spinning Dark-Glass Vinyl Screensaver:** Pressing **Back** at Home origin (or idling for 2.5 minutes) smoothly hides all rows and morphs into a pure-canvas cinema showcase — or a **Spinning Dark-Glass Vinyl Record** with album art whenever background music is playing.
- **Sound-Reactive Edge Breathing:** When background audio plays, softly pulses the outer 2–3 px screen bezel on low-frequency beats (no cluttered equalizer bars).
- **Corner Shadow Clock:** Faint angled shadow cast from the focused row rotating slowly across the wallpaper based on the real hour of the day.
- **Living Cinema Camera Drift + D-Pad Parallax:** Subtle slow gimbal drift layered over responsive D-pad wallpaper parallax.
- **Dynamic Multi-Wallpaper Theme Switcher:** Drop 2+ untouched 4K `.jpg` wallpapers into `wallpapers/` — 1 click crossfades wallpapers and automatically extracts & crossfades the entire Liquid Glass accent palette.
- **Spatial Procedural UI Audio:** Lightweight synthesized tactile glass ticks on focus glide + warm sub-bass swell on Aperture Launch.

### Daily-Driver TV Controls
- **Quick-Connect Bluetooth Audio Pill:** Automatically appears in the top bar when Bluetooth headphones or a soundbar connect, displaying live battery `%`.
- **Glass Sleep Timer:** `15 / 30 / 60 / 90 min` auto-standby timer with a glowing countdown progress arc along the top rim of the Clock card.
- **Cinema Night Vision Mode:** Tap the moon pill or **long-press Back** anywhere on Home to smoothly dim the entire UI to a ~15% dark-crimson OLED theater glaze.
- **Floating Glass Quick Control Panel:** **Hold Home** from *any* app to summon Settings, Picture, Bluetooth & Audio, Wi-Fi, Apps, and Power Menu without leaving your show.
- **Built-In 24/7 On-TV Web Remote (`http://<TV_IP>:8765`):** Hosted directly on the TV inside `HomeKeyService` with zero Mac/PC required! Anyone on your home Wi-Fi can open `http://<TV_IP>:8765` from their phone or laptop (add to Home Screen for a full-screen remote with zero rapid-tap zoom and zero side-scroll) for tactile D-Pad, Volume, Mute, Live Now Playing + Prev/Play-Pause/Next, Quick Text Input into TV search bars, one-tap App Switcher, Android 11+ native screenshots, and CleanYourTV launcher maintenance. Tap **Enable Full In-App D-Pad** once (and select **Always allow** on the TV dialog) for hardware-level D-Pad and search typing inside every app (Netflix, Prime, SmartTube, etc.) via local loopback ADB (`127.0.0.1:5555`). *(Note: stays reachable during light standby when Doze-whitelisted, while full hardware power-off suspends the TV CPU until woken via physical remote / Wake-on-LAN.)*

---

## Quick Start (Prebuilt APK — No Coding Needed)

> Full step-by-step instructions for every TV brand (including setting as default launcher, finding your remote's button codes, SmartTube background play, and reverting to stock) are in **[SETUP_OTHER_TVS.md](SETUP_OTHER_TVS.md)**.

### 1. Enable Debugging on Your TV
On your TV: **Settings → System → About → Android TV OS build** (click 7 times to unlock Developer options) → **Developer options → USB debugging / Wireless debugging → ON**. Note your TV's IP address (e.g., `192.168.1.50`).

### 2. Drop Your Own Wallpapers (Optional)
Place one or more untouched 1080p/4K `.jpg` images into:
```
themes/liquid-glass-crimson/wallpapers/01-main.jpg
themes/liquid-glass-crimson/wallpapers/02-second.jpg
```

### 3. Install in One Command (macOS / Linux)
```bash
TV_HOST=192.168.1.50:5555 bash install-quick.sh
```
*(Install `adb` first if needed: `brew install android-platform-tools` on macOS, `sudo apt install adb` on Ubuntu/Debian, or download Google Platform-Tools on Windows.)*

---

## Web Remote Control (Phone & Desktop — Two Options Included)

This repo includes **both** a zero-PC on-TV remote *and* a companion Mac/Desktop ADB remote in **[`remote/`](remote/README.md)**:

### Option 1 — Built-In 24/7 On-TV Phone Remote (Recommended, Zero Mac/PC)
Once installed, the launcher itself hosts a minimalist dark-glass remote at:
```
http://<YOUR_TV_IP>:8765
```
- Works for **anyone connected to your home Wi-Fi** (iPhone, Android, iPad, laptop) with **no app install and no computer running**—add to your phone's Home Screen for a full-screen remote with zero rapid-tap zoom and zero horizontal scroll.
- Includes D-Pad, Volume/Mute, **Live Now Playing + Prev/Play-Pause/Next**, Quick Text Input into TV search bars, dynamic App Switcher, Android 11+ native Screenshots, and CleanYourTV launcher maintenance.
- Tap **`Enable Full In-App D-Pad`** once (and click **Always allow** on the TV popup) for hardware-level D-Pad & typing inside Netflix, Prime, SmartTube, and every third-party app.

### Option 2 — Companion Mac / Desktop ADB Remote ([`remote/`](remote/README.md))
Zero-dependency Python 3 server (`remote/server.py`) that adds **Wake-on-LAN (WoL)** when the TV is asleep, **Mac keyboard shortcuts**, auto-saving TV screenshots straight to `~/Downloads`, Bonjour port auto-discovery, and an optional always-on macOS LaunchAgent:
```bash
python3 remote/server.py
# Or install as an always-on macOS background service:
./remote/install-service.sh
```

---

## Building From Source

Requires **JDK 17** and **Android SDK** (`launcher/local.properties` with `sdk.dir=/path/to/Android/sdk`):

```bash
cd launcher
./gradlew assembleRelease
```
The compiled APK is output at `launcher/app/build/outputs/apk/release/app-release.apk`.

---

## Credits & License

Built on top of **[CleanYourTV](https://github.com/Gathin23/cleanyourtv)** (MIT License — see [LICENSE](LICENSE)). All original CleanYourTV docs, theme tooling (`tools/theme.sh`), and device guides (`docs/`, `examples/`) are preserved.
