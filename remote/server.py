#!/usr/bin/env python3
"""
CleanYourTV Remote — Minimalist, local-first Android TV Control Panel & ADB Remote.
Zero third-party dependencies (Python 3 standard library only).
Serves the single-page UI on localhost and your local Wi-Fi network.
"""

import datetime
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import threading
import time
from http import HTTPStatus
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlparse

BASE_DIR = Path(__file__).resolve().parent
STATIC_DIR = BASE_DIR / "static"
STATE_FILE = BASE_DIR / ".state.json"
DOWNLOADS_DIR = Path.home() / "Downloads"
DEFAULT_PORT = int(os.environ.get("PORT", "8765"))
TARGET_LAUNCHER = "com.gathin.tvhome"
TARGET_HOME_COMPONENT = "com.gathin.tvhome/.MainActivity"

ADB_LOCK = threading.Lock()
LATEST_SCREENSHOT = {"bytes": None, "filename": None, "saved_path": None, "captured_at": None}

# Ordered app catalog — dynamically resolved against `pm list packages` on the connected TV
APP_CATALOG = [
    # Dock apps
    {
        "id": "youtube",
        "name": "YouTube",
        "group": "dock",
        "icon": "youtube",
        "candidates": ["org.smarttube.stable", "com.google.android.youtube.tv"],
        "keywords": ["smarttube", "youtube.tv"],
    },
    {
        "id": "netflix",
        "name": "Netflix",
        "group": "dock",
        "icon": "netflix",
        "candidates": ["com.netflix.ninja", "com.netflix.mediaclient"],
        "keywords": ["netflix.ninja", "netflix"],
    },
    {
        "id": "prime",
        "name": "Prime Video",
        "group": "dock",
        "icon": "prime",
        "candidates": ["com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"],
        "keywords": ["amazonvideo"],
    },
    {
        "id": "appletv",
        "name": "Apple TV",
        "group": "dock",
        "icon": "appletv",
        "candidates": ["com.apple.atve.androidtv.appletv", "com.apple.atve.sony.appletv"],
        "keywords": ["appletv"],
    },
    {
        "id": "airplay",
        "name": "AirPlay Server",
        "group": "dock",
        "icon": "airplay",
        "candidates": ["io.github.jqssun.airplay"],
        "keywords": ["airplay"],
    },
    {
        "id": "surfshark",
        "name": "Surfshark",
        "group": "dock",
        "icon": "surfshark",
        "candidates": ["com.surfshark.vpnclient.android"],
        "keywords": ["surfshark"],
    },
    {
        "id": "jiohotstar",
        "name": "JioHotstar",
        "group": "dock",
        "icon": "hotstar",
        "candidates": ["in.startv.hotstar", "in.startv.hotstaronly"],
        "keywords": ["hotstar"],
    },
    # Extra apps
    {
        "id": "smarttube",
        "name": "SmartTube",
        "group": "extra",
        "icon": "smarttube",
        "candidates": ["org.smarttube.stable", "com.liskovsoft.smarttubetv2", "com.teamsmart.videomanager.tv"],
        "keywords": ["smarttube"],
    },
    {
        "id": "youtube_stock",
        "name": "YouTube (Stock)",
        "group": "extra",
        "icon": "youtube",
        "candidates": ["com.google.android.youtube.tv"],
        "keywords": ["youtube.tv"],
    },
    {
        "id": "vlc",
        "name": "VLC",
        "group": "extra",
        "icon": "vlc",
        "candidates": ["org.videolan.vlc"],
        "keywords": ["videolan.vlc"],
    },
    {
        "id": "airtel",
        "name": "Airtel Xstream",
        "group": "extra",
        "icon": "airtel",
        "candidates": ["tv.airtel.xstream.tvapp", "tv.accedo.airtel.wynk"],
        "keywords": ["airtel.xstream", "xstream"],
    },
    {
        "id": "sonyliv",
        "name": "SonyLIV",
        "group": "extra",
        "icon": "sonyliv",
        "candidates": ["com.sonyliv", "com.jiotv.sonyliv"],
        "keywords": ["sonyliv"],
    },
]

KEYMAP = {
    "up": "KEYCODE_DPAD_UP",
    "down": "KEYCODE_DPAD_DOWN",
    "left": "KEYCODE_DPAD_LEFT",
    "right": "KEYCODE_DPAD_RIGHT",
    "ok": "KEYCODE_DPAD_CENTER",
    "enter": "KEYCODE_ENTER",
    "back": "KEYCODE_BACK",
    "home": "KEYCODE_HOME",
    "menu": "KEYCODE_MENU",
    "vol_up": "KEYCODE_VOLUME_UP",
    "vol_down": "KEYCODE_VOLUME_DOWN",
    "mute": "KEYCODE_VOLUME_MUTE",
    "power": "KEYCODE_POWER",
    "sleep": "KEYCODE_SLEEP",
    "play_pause": "KEYCODE_MEDIA_PLAY_PAUSE",
    "media_prev": "KEYCODE_MEDIA_PREVIOUS",
    "media_next": "KEYCODE_MEDIA_NEXT",
    "backspace": "KEYCODE_DEL",
}


def find_adb() -> str:
    env_adb = os.environ.get("ADB_BINARY")
    if env_adb and os.path.isfile(env_adb):
        return env_adb
    for candidate in ("/opt/homebrew/bin/adb", "/usr/local/bin/adb", shutil.which("adb")):
        if candidate and os.path.isfile(candidate):
            return candidate
    return ""


def load_state() -> dict:
    if STATE_FILE.exists():
        try:
            return json.loads(STATE_FILE.read_text(encoding="utf-8"))
        except Exception:
            pass
    return {"target": ""}


def save_state(data: dict) -> None:
    try:
        STATE_FILE.write_text(json.dumps(data, indent=2), encoding="utf-8")
    except Exception:
        pass


def get_lan_ip() -> str:
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


def get_local_hostname() -> str:
    """Return macOS Bonjour LocalHostName (e.g. 'Deepaks-MacBook-Air-2') for stable .local LAN access."""
    try:
        proc = subprocess.run(["scutil", "--get", "LocalHostName"], capture_output=True, text=True, timeout=2)
        if proc.returncode == 0 and proc.stdout.strip():
            return proc.stdout.strip()
    except Exception:
        pass
    host = socket.gethostname().split(".")[0].strip()
    return host or ""


def get_mdns_url() -> str:
    host = get_local_hostname()
    return f"http://{host}.local:{DEFAULT_PORT}" if host else ""


def discover_adb_tls_targets(preferred_ip: str = ""):
    """Discover active Android 11-14 Wireless Debugging endpoints via macOS Bonjour (_adb-tls-connect._tcp)."""
    if not shutil.which("dns-sd"):
        return []
    instances = []
    try:
        proc = subprocess.Popen(
            ["dns-sd", "-B", "_adb-tls-connect._tcp", "local."],
            stdout=subprocess.PIPE,
            stderr=subprocess.DEVNULL,
            text=True,
        )
        time.sleep(1.2)
        proc.terminate()
        try:
            out, _ = proc.communicate(timeout=1.5)
        except Exception:
            proc.kill()
            out = ""
        for line in out.splitlines():
            if "Add" in line and "_adb-tls-connect._tcp." in line:
                parts = line.split("_adb-tls-connect._tcp.", 1)
                if len(parts) == 2 and parts[1].strip():
                    inst = parts[1].strip()
                    if inst not in instances:
                        instances.append(inst)
    except Exception:
        return []

    found = []
    for inst in instances[:4]:
        try:
            proc = subprocess.Popen(
                ["dns-sd", "-L", inst, "_adb-tls-connect._tcp", "local."],
                stdout=subprocess.PIPE,
                stderr=subprocess.DEVNULL,
                text=True,
            )
            time.sleep(1.0)
            proc.terminate()
            try:
                out, _ = proc.communicate(timeout=1.5)
            except Exception:
                proc.kill()
                out = ""
            m = re.search(r"can be reached at\s+([^\s:]+):(\d+)", out)
            if not m:
                continue
            host_name, port = m.group(1).rstrip("."), m.group(2)
            ip = preferred_ip
            try:
                ip = socket.gethostbyname(host_name)
            except Exception:
                pass
            if ip and port.isdigit():
                cand = f"{ip}:{port}"
                if cand not in found:
                    found.append(cand)
        except Exception:
            continue
    if preferred_ip:
        found.sort(key=lambda t: (0 if t.startswith(preferred_ip + ":") else 1, t))
    return found


def auto_reconnect_tv():
    """Silently restore ADB connection across sleep, Wi-Fi hiccups, or rotated Android 14 ports."""
    devices = list_devices()
    if any(d["status"] == "device" for d in devices):
        return True
    state = load_state()
    saved = state.get("target", "").strip()
    if not saved:
        return False
    ip = saved.split(":")[0]
    candidates = [saved]
    if not saved.endswith(":5555"):
        candidates.append(f"{ip}:5555")
    for cand in discover_adb_tls_targets(preferred_ip=ip):
        if cand not in candidates:
            candidates.append(cand)
    for cand in candidates:
        ok, _ = connect_tv(cand)
        if ok:
            return True
    return False


def start_keepalive_worker():
    """Background daemon thread keeping the TV ADB session alive 24/7 on the home network."""
    def loop():
        while True:
            try:
                auto_reconnect_tv()
            except Exception:
                pass
            time.sleep(25)

    t = threading.Thread(target=loop, name="adb-keepalive", daemon=True)
    t.start()


def run_adb(args, timeout=8, binary=False):
    adb = find_adb()
    if not adb:
        return False, (b"" if binary else "adb binary not found")
    cmd = [adb] + list(args)
    try:
        proc = subprocess.run(cmd, capture_output=True, timeout=timeout)
        if binary:
            return proc.returncode == 0, proc.stdout if proc.returncode == 0 else proc.stderr
        out = (proc.stdout.decode("utf-8", "replace") + proc.stderr.decode("utf-8", "replace")).strip()
        return proc.returncode == 0, out
    except subprocess.TimeoutExpired:
        return False, (b"" if binary else "ADB command timed out")
    except Exception as exc:
        return False, (b"" if binary else str(exc))


def list_devices():
    ok, out = run_adb(["devices", "-l"], timeout=5)
    if not ok:
        return []
    devices = []
    for line in out.splitlines()[1:]:
        line = line.strip()
        if not line or line.startswith("*"):
            continue
        parts = line.split()
        if len(parts) < 2:
            continue
        serial, status = parts[0], parts[1]
        meta = {}
        for token in parts[2:]:
            if ":" in token:
                k, v = token.split(":", 1)
                meta[k] = v
        devices.append({"serial": serial, "status": status, "meta": meta})
    return devices


def pick_active_serial(devices):
    state = load_state()
    saved = state.get("target", "").strip()
    online = [d for d in devices if d["status"] == "device"]
    if saved:
        for d in online:
            if d["serial"] == saved:
                return saved
    if online:
        return online[0]["serial"]
    return saved


def get_tv_health():
    adb = find_adb()
    adb_ver = ""
    if adb:
        ok, v = run_adb(["version"], timeout=4)
        if ok:
            adb_ver = v.splitlines()[0] if v else ""
    devices = list_devices()
    state = load_state()
    serial = pick_active_serial(devices)
    online_serials = {d["serial"] for d in devices if d["status"] == "device"}
    connected = bool(serial and serial in online_serials)

    info = {
        "adb_available": bool(adb),
        "adb_path": adb,
        "adb_version": adb_ver,
        "connected": connected,
        "target": serial or state.get("target", ""),
        "saved_target": state.get("target", ""),
        "devices": devices,
        "model": "",
        "android_version": "",
        "sdk": "",
        "home_activity": "",
        "home_ok": False,
        "home_hijacked": False,
        "hijacker": "",
        "setupwraith_enabled": False,
        "launcherx_enabled": False,
        "lan_url": f"http://{get_lan_ip()}:{DEFAULT_PORT}",
        "mdns_url": get_mdns_url(),
    }

    if connected:
        script = (
            "echo MODEL=$(getprop ro.product.model); "
            "echo ANDROID=$(getprop ro.build.version.release); "
            "echo SDK=$(getprop ro.build.version.sdk); "
            "echo HOME=$(cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tail -n 1); "
            "echo EN=$(pm list packages -e | grep -E 'launcherx|setupwraith|tvhome' | tr '\\n' ',')"
        )
        ok, out = run_adb(["-s", serial, "shell", script], timeout=6)
        if ok:
            kv = {}
            for line in out.splitlines():
                if "=" in line:
                    k, v = line.split("=", 1)
                    kv[k.strip()] = v.strip()
            info["model"] = kv.get("MODEL", "")
            info["android_version"] = kv.get("ANDROID", "")
            info["sdk"] = kv.get("SDK", "")
            home = kv.get("HOME", "")
            info["home_activity"] = home
            info["home_ok"] = TARGET_LAUNCHER in home
            if home and TARGET_LAUNCHER not in home and "No activity found" not in home:
                info["home_hijacked"] = True
                info["hijacker"] = home.split("/")[0]
            en = kv.get("EN", "")
            info["setupwraith_enabled"] = "com.google.android.tungsten.setupwraith" in en
            info["launcherx_enabled"] = "com.google.android.apps.tv.launcherx" in en
    return info


def lookup_arp_mac(ip: str) -> str:
    """Read TV MAC address from local ARP cache (used for Wake-on-LAN when TV is asleep)."""
    if not ip:
        return ""
    try:
        proc = subprocess.run(["arp", "-n", ip], capture_output=True, text=True, timeout=2)
        m = re.search(r"([0-9a-fA-F]{1,2}(?::[0-9a-fA-F]{1,2}){5})", proc.stdout)
        if m:
            parts = [p.zfill(2) for p in m.group(1).split(":")]
            return ":".join(parts).upper()
    except Exception:
        pass
    return ""


def send_wol_packet(mac: str) -> bool:
    """Broadcast a Wake-on-LAN magic packet (UDP port 9) to wake the TV from standby."""
    cleaned = re.sub(r"[^0-9A-Fa-f]", "", mac or "")
    if len(cleaned) != 12:
        return False
    try:
        mac_bytes = bytes.fromhex(cleaned)
        magic = b"\xff" * 6 + mac_bytes * 16
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
            s.sendto(magic, ("255.255.255.255", 9))
            s.sendto(magic, ("255.255.255.255", 7))
        return True
    except Exception:
        return False


def connect_tv(target: str):
    target = target.strip()
    if not target:
        return False, "Enter a TV IP:Port (e.g. 192.168.1.11:5555)"
    if ":" not in target:
        target = f"{target}:5555"
    # Validate basic host:port format to prevent injection
    if not re.match(r"^[A-Za-z0-9.\-]+:\d{1,5}$", target):
        return False, "Invalid IP:Port format"

    with ADB_LOCK:
        ok, out = run_adb(["connect", target], timeout=6)
        if not ok or "No route to host" in out or "cannot connect" in out.lower():
            # Recover stale macOS ADB daemon Local Network socket automatically
            run_adb(["kill-server"], timeout=5)
            run_adb(["start-server"], timeout=6)
            ok, out = run_adb(["connect", target], timeout=6)

    connected = ok and ("connected to" in out.lower() or "already connected" in out.lower())
    if connected:
        state = load_state()
        state["target"] = target
        mac = lookup_arp_mac(target.split(":")[0])
        if mac:
            state["mac"] = mac
        save_state(state)
    return connected, out


def resolve_apps(serial: str):
    if not serial:
        return []
    ok, out = run_adb(["-s", serial, "shell", "pm list packages -e"], timeout=6)
    installed = set()
    if ok:
        for line in out.splitlines():
            line = line.strip()
            if line.startswith("package:"):
                installed.add(line[len("package:"):].strip())

    resolved = []
    for app in APP_CATALOG:
        pkg = None
        for cand in app["candidates"]:
            if cand in installed:
                pkg = cand
                break
        if not pkg:
            for kw in app["keywords"]:
                for p in sorted(installed):
                    if kw in p.lower():
                        pkg = p
                        break
                if pkg:
                    break
        resolved.append({
            "id": app["id"],
            "name": app["name"],
            "group": app["group"],
            "icon": app["icon"],
            "package": pkg,
            "installed": bool(pkg),
        })
    return resolved


def launch_package(serial: str, package: str):
    if not re.match(r"^[A-Za-z0-9._]+$", package):
        return False, "Invalid package name"
    # Prefer Leanback TV launcher intent; fallback to standard LAUNCHER
    script = (
        f"am start -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -p {package} 2>&1 "
        f"|| monkey -p {package} -c android.intent.category.LEANBACK_LAUNCHER 1 2>&1 "
        f"|| monkey -p {package} -c android.intent.category.LAUNCHER 1 2>&1"
    )
    ok, out = run_adb(["-s", serial, "shell", script], timeout=6)
    if "Error" in out or "unable to resolve" in out.lower():
        ok2, out2 = run_adb(
            ["-s", serial, "shell", f"monkey -p {package} -c android.intent.category.LEANBACK_LAUNCHER 1 || monkey -p {package} -c android.intent.category.LAUNCHER 1"],
            timeout=6,
        )
        return ok2, out2
    return ok, out


def escape_adb_text(text: str) -> str:
    # ADB `input text` takes %s for space and needs shell metacharacters escaped
    out = []
    for ch in text:
        if ch == " ":
            out.append("%s")
        elif ch in "\\\"'`$&|;<>()[]{}*?!#~":
            out.append("\\" + ch)
        elif 32 <= ord(ch) <= 126:
            out.append(ch)
    return "".join(out)


def send_text(serial: str, text: str, press_enter: bool = False):
    cleaned = text.strip()
    if not cleaned:
        return False, "Text is empty"
    escaped = escape_adb_text(cleaned)
    cmd = f'input text "{escaped}"'
    if press_enter:
        cmd += " && input keyevent KEYCODE_ENTER"
    return run_adb(["-s", serial, "shell", cmd], timeout=6)


def capture_screenshot(serial: str):
    ok, raw = run_adb(["-s", serial, "exec-out", "screencap", "-p"], timeout=12, binary=True)
    if not ok or not raw or not raw.startswith(b"\x89PNG"):
        msg = raw.decode("utf-8", "replace") if isinstance(raw, bytes) else str(raw)
        return False, msg or "Failed to capture screenshot"
    ts = datetime.datetime.now().strftime("%Y%m%d-%H%M%S")
    filename = f"lumio-tv-{ts}.png"
    DOWNLOADS_DIR.mkdir(parents=True, exist_ok=True)
    saved_path = DOWNLOADS_DIR / filename
    saved_path.write_bytes(raw)
    LATEST_SCREENSHOT["bytes"] = raw
    LATEST_SCREENSHOT["filename"] = filename
    LATEST_SCREENSHOT["saved_path"] = str(saved_path)
    LATEST_SCREENSHOT["captured_at"] = datetime.datetime.now().strftime("%H:%M:%S")
    return True, {
        "filename": filename,
        "saved_path": str(saved_path),
        "captured_at": LATEST_SCREENSHOT["captured_at"],
        "size_kb": round(len(raw) / 1024, 1),
    }


def reapply_home_launcher(serial: str, disable_hijackers: bool = False):
    steps = []
    # Check Wi-Fi owner before any optional setupwraith disable
    wifi_owner = ""
    ok_w, out_w = run_adb(["-s", serial, "shell", "dumpsys wifi | grep -oE 'Currently Connected: [a-z]*|cname=[^ ]*'"], timeout=6)
    if ok_w:
        wifi_owner = out_w

    if disable_hijackers:
        ok_l, out_l = run_adb(["-s", serial, "shell", "pm disable-user --user 0 com.google.android.apps.tv.launcherx"], timeout=6)
        steps.append(f"launcherx: {out_l or ('ok' if ok_l else 'failed')}")
        # Only disable setupwraith if active Wi-Fi is NOT owned by setupwraith
        if "Currently Connected: true" in wifi_owner and "setupwraith" in wifi_owner.split("Currently Connected: true")[1][:120]:
            steps.append("setupwraith: SKIPPED (owns active Wi-Fi — forget & rejoin Wi-Fi in Settings first)")
        else:
            ok_s, out_s = run_adb(["-s", serial, "shell", "pm disable-user --user 0 com.google.android.tungsten.setupwraith"], timeout=6)
            steps.append(f"setupwraith: {out_s or ('ok' if ok_s else 'failed')}")

    ok_h, out_h = run_adb(["-s", serial, "shell", f"cmd package set-home-activity {TARGET_HOME_COMPONENT}"], timeout=6)
    steps.append(f"set-home-activity: {out_h or ('ok' if ok_h else 'failed')}")

    ok_a, _ = run_adb(
        ["-s", serial, "shell", "settings put secure enabled_accessibility_services com.gathin.tvhome/.HomeKeyService; settings put secure accessibility_enabled 1"],
        timeout=6,
    )
    steps.append(f"HomeKeyService: {'bound' if ok_a else 'warn'}")

    run_adb(["-s", serial, "shell", f"am start -a android.intent.action.MAIN -c android.intent.category.HOME {TARGET_HOME_COMPONENT}"], timeout=6)
    health = get_tv_health()
    return True, {"steps": steps, "health": health}


class RemoteHandler(SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=str(STATIC_DIR), **kwargs)

    def log_message(self, fmt, *args):
        sys.stderr.write(f"[tv-remote] {self.address_string()} - {fmt % args}\n")

    def send_json(self, payload, status=HTTPStatus.OK):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def read_json(self):
        length = int(self.headers.get("Content-Length", "0") or "0")
        if length <= 0:
            return {}
        raw = self.rfile.read(length)
        try:
            return json.loads(raw.decode("utf-8"))
        except Exception:
            return {}

    def do_GET(self):
        parsed = urlparse(self.path)
        path = parsed.path

        if path == "/api/health":
            self.send_json(get_tv_health())
            return

        if path == "/api/apps":
            health = get_tv_health()
            apps = resolve_apps(health["target"]) if health["connected"] else [
                {**{k: a[k] for k in ("id", "name", "group", "icon")}, "package": a["candidates"][0], "installed": False}
                for a in APP_CATALOG
            ]
            self.send_json({"connected": health["connected"], "apps": apps})
            return

        if path == "/api/screenshot/latest":
            data = LATEST_SCREENSHOT["bytes"]
            if not data:
                self.send_json({"error": "No screenshot captured yet"}, HTTPStatus.NOT_FOUND)
                return
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", "image/png")
            self.send_header("Content-Length", str(len(data)))
            self.send_header("Cache-Control", "no-store")
            if parsed.query == "download=1" and LATEST_SCREENSHOT["filename"]:
                self.send_header("Content-Disposition", f'attachment; filename="{LATEST_SCREENSHOT["filename"]}"')
            self.end_headers()
            self.wfile.write(data)
            return

        if path == "/" or path == "":
            self.path = "/index.html"
        return super().do_GET()

    def do_POST(self):
        path = urlparse(self.path).path
        body = self.read_json()

        if path == "/api/connect":
            target = body.get("target", "")
            ok, msg = connect_tv(target)
            health = get_tv_health()
            self.send_json({"ok": ok, "message": msg, "health": health}, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
            return

        health = get_tv_health()
        if not health["connected"]:
            if auto_reconnect_tv():
                health = get_tv_health()
        if not health["connected"]:
            # Allow Power button to send a Wake-on-LAN magic packet even while the TV is asleep/offline
            if path == "/api/key" and str(body.get("key", "")).lower().strip() == "power":
                mac = load_state().get("mac", "")
                if mac and send_wol_packet(mac):
                    self.send_json({"ok": True, "output": f"Sent Wake-on-LAN packet to {mac}"})
                    return
            self.send_json({"ok": False, "error": "TV is offline. Connect first (or wake TV)."}, HTTPStatus.SERVICE_UNAVAILABLE)
            return
        serial = health["target"]

        if path == "/api/key":
            key = str(body.get("key", "")).lower().strip()
            if key == "settings":
                ok, out = run_adb(["-s", serial, "shell", "am start -a android.settings.SETTINGS"], timeout=6)
                self.send_json({"ok": ok, "output": out})
                return
            keycode = KEYMAP.get(key)
            if not keycode:
                self.send_json({"ok": False, "error": f"Unknown key: {key}"}, HTTPStatus.BAD_REQUEST)
                return
            ok, out = run_adb(["-s", serial, "shell", f"input keyevent {keycode}"], timeout=5)
            self.send_json({"ok": ok, "output": out})
            return

        if path == "/api/text":
            text = str(body.get("text", ""))
            press_enter = bool(body.get("enter", False))
            ok, out = send_text(serial, text, press_enter=press_enter)
            self.send_json({"ok": ok, "output": out}, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
            return

        if path == "/api/launch":
            pkg = str(body.get("package", "")).strip()
            ok, out = launch_package(serial, pkg)
            self.send_json({"ok": ok, "output": out}, HTTPStatus.OK if ok else HTTPStatus.BAD_REQUEST)
            return

        if path == "/api/screenshot":
            ok, res = capture_screenshot(serial)
            if not ok:
                self.send_json({"ok": False, "error": res}, HTTPStatus.INTERNAL_SERVER_ERROR)
                return
            self.send_json({"ok": True, **res, "preview_url": f"/api/screenshot/latest?t={int(time.time()*1000)}"})
            return

        if path == "/api/launcher/reapply":
            disable_hijackers = bool(body.get("disable_hijackers", False))
            ok, res = reapply_home_launcher(serial, disable_hijackers=disable_hijackers)
            self.send_json({"ok": ok, **res})
            return

        self.send_json({"ok": False, "error": "Not found"}, HTTPStatus.NOT_FOUND)


def main():
    port = DEFAULT_PORT
    lan_ip = get_lan_ip()
    mdns_url = get_mdns_url()
    start_keepalive_worker()
    server = ThreadingHTTPServer(("0.0.0.0", port), RemoteHandler)
    print(f"CleanYourTV Remote running:")
    print(f"  Local:   http://localhost:{port}")
    print(f"  Wi-Fi:   http://{lan_ip}:{port}")
    if mdns_url:
        print(f"  mDNS:    {mdns_url}")
    print(f"  ADB:     {find_adb() or 'NOT FOUND'}")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down...")
        server.server_close()


if __name__ == "__main__":
    main()
