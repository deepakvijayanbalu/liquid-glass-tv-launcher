package com.gathin.tvhome;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.media.AudioManager;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.KeyEvent;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Collections;
import java.util.Date;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Always-on standalone HTTP Remote Server hosted directly on the Android TV (port 8765).
 * Works 24/7 for every phone, tablet, or laptop on the home Wi-Fi even with zero MacBook running.
 * Uses native Android APIs (AudioManager, MediaSession, PackageManager, AccessibilityService) plus
 * local loopback ADB (127.0.0.1:5555) with Accessibility fallback for in-app D-Pad & text input.
 */
final class TvRemoteServer {

    static final int PORT = 8765;
    private static final String TARGET_LAUNCHER = "com.gathin.tvhome";
    private static volatile TvRemoteServer instance;

    private static final class AppSpec {
        final String id, name, group, icon;
        final String[] candidates, keywords;
        AppSpec(String id, String name, String group, String icon, String[] candidates, String[] keywords) {
            this.id = id;
            this.name = name;
            this.group = group;
            this.icon = icon;
            this.candidates = candidates;
            this.keywords = keywords;
        }
    }

    private static final AppSpec[] CATALOG = new AppSpec[]{
            new AppSpec("youtube", "YouTube", "dock", "youtube",
                    new String[]{"org.smarttube.stable", "com.google.android.youtube.tv"}, new String[]{"smarttube", "youtube.tv"}),
            new AppSpec("netflix", "Netflix", "dock", "netflix",
                    new String[]{"com.netflix.ninja", "com.netflix.mediaclient"}, new String[]{"netflix.ninja", "netflix"}),
            new AppSpec("prime", "Prime Video", "dock", "prime",
                    new String[]{"com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"}, new String[]{"amazonvideo"}),
            new AppSpec("appletv", "Apple TV", "dock", "appletv",
                    new String[]{"com.apple.atve.androidtv.appletv", "com.apple.atve.sony.appletv"}, new String[]{"appletv"}),
            new AppSpec("airplay", "AirPlay Server", "dock", "airplay",
                    new String[]{"io.github.jqssun.airplay"}, new String[]{"airplay"}),
            new AppSpec("surfshark", "Surfshark", "dock", "surfshark",
                    new String[]{"com.surfshark.vpnclient.android"}, new String[]{"surfshark"}),
            new AppSpec("jiohotstar", "JioHotstar", "dock", "hotstar",
                    new String[]{"in.startv.hotstar", "in.startv.hotstaronly"}, new String[]{"hotstar"}),
            new AppSpec("smarttube", "SmartTube", "extra", "smarttube",
                    new String[]{"org.smarttube.stable", "com.liskovsoft.smarttubetv2", "com.teamsmart.videomanager.tv"}, new String[]{"smarttube"}),
            new AppSpec("youtube_stock", "YouTube (Stock)", "extra", "youtube",
                    new String[]{"com.google.android.youtube.tv"}, new String[]{"youtube.tv"}),
            new AppSpec("vlc", "VLC", "extra", "vlc",
                    new String[]{"org.videolan.vlc"}, new String[]{"videolan.vlc"}),
            new AppSpec("airtel", "Airtel Xstream", "extra", "airtel",
                    new String[]{"tv.airtel.xstream.tvapp", "tv.accedo.airtel.wynk"}, new String[]{"airtel.xstream", "xstream"}),
            new AppSpec("sonyliv", "SonyLIV", "extra", "sonyliv",
                    new String[]{"com.sonyliv", "com.jiotv.sonyliv"}, new String[]{"sonyliv"}),
    };

    private static final Map<String, Integer> KEYCODES = new HashMap<>();
    private static final Map<String, String> ADB_KEYCODES = new HashMap<>();
    static {
        KEYCODES.put("up", KeyEvent.KEYCODE_DPAD_UP);
        KEYCODES.put("down", KeyEvent.KEYCODE_DPAD_DOWN);
        KEYCODES.put("left", KeyEvent.KEYCODE_DPAD_LEFT);
        KEYCODES.put("right", KeyEvent.KEYCODE_DPAD_RIGHT);
        KEYCODES.put("ok", KeyEvent.KEYCODE_DPAD_CENTER);
        KEYCODES.put("enter", KeyEvent.KEYCODE_ENTER);
        KEYCODES.put("back", KeyEvent.KEYCODE_BACK);
        KEYCODES.put("home", KeyEvent.KEYCODE_HOME);
        KEYCODES.put("menu", KeyEvent.KEYCODE_MENU);
        KEYCODES.put("backspace", KeyEvent.KEYCODE_DEL);

        ADB_KEYCODES.put("up", "KEYCODE_DPAD_UP");
        ADB_KEYCODES.put("down", "KEYCODE_DPAD_DOWN");
        ADB_KEYCODES.put("left", "KEYCODE_DPAD_LEFT");
        ADB_KEYCODES.put("right", "KEYCODE_DPAD_RIGHT");
        ADB_KEYCODES.put("ok", "KEYCODE_DPAD_CENTER");
        ADB_KEYCODES.put("enter", "KEYCODE_ENTER");
        ADB_KEYCODES.put("back", "KEYCODE_BACK");
        ADB_KEYCODES.put("home", "KEYCODE_HOME");
        ADB_KEYCODES.put("menu", "KEYCODE_MENU");
        ADB_KEYCODES.put("backspace", "KEYCODE_DEL");
    }

    private final Context ctx;
    private final AudioManager audio;
    private final PowerManager power;
    private final NowPlayingHelper nowPlaying;
    private final LocalAdbClient localAdb;
    private final ExecutorService pool = Executors.newFixedThreadPool(8);

    private ServerSocket serverSocket;
    private WifiManager.WifiLock wifiLock;
    private volatile boolean running;
    private volatile byte[] latestShotBytes;
    private volatile String latestShotName = "lumio-tv.png";

    private TvRemoteServer(Context context) {
        this.ctx = context.getApplicationContext();
        this.audio = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        this.power = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
        this.nowPlaying = new NowPlayingHelper(ctx);
        this.localAdb = new LocalAdbClient(ctx);
    }

    static synchronized void ensureStarted(Context context) {
        if (instance != null && instance.running) return;
        TvRemoteServer srv = new TvRemoteServer(context);
        if (srv.start()) {
            instance = srv;
        }
    }

    private boolean start() {
        try {
            serverSocket = new ServerSocket();
            serverSocket.setReuseAddress(true);
            serverSocket.bind(new java.net.InetSocketAddress(PORT));
            running = true;
            acquireWifiLock();
            registerMdns();
            // Silent check if loopback ADB is already authorized (no dialog popup on boot)
            pool.execute(() -> localAdb.connect(false));
            Thread acceptThread = new Thread(this::acceptLoop, "TvRemoteServer");
            acceptThread.setDaemon(true);
            acceptThread.start();
            return true;
        } catch (IOException e) {
            running = false;
            return false;
        }
    }

    private void acquireWifiLock() {
        try {
            WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return;
            int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            wifiLock = wm.createWifiLock(mode, "tvhome:remote_server");
            wifiLock.setReferenceCounted(false);
            wifiLock.acquire();
        } catch (RuntimeException ignored) {
        }
    }

    private void registerMdns() {
        try {
            NsdManager nsd = (NsdManager) ctx.getSystemService(Context.NSD_SERVICE);
            if (nsd == null) return;
            NsdServiceInfo info = new NsdServiceInfo();
            info.setServiceName("LumioTV-Remote");
            info.setServiceType("_http._tcp.");
            info.setPort(PORT);
            nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, new NsdManager.RegistrationListener() {
                @Override public void onServiceRegistered(NsdServiceInfo nsdServiceInfo) {}
                @Override public void onRegistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {}
                @Override public void onServiceUnregistered(NsdServiceInfo arg0) {}
                @Override public void onUnregistrationFailed(NsdServiceInfo serviceInfo, int errorCode) {}
            });
        } catch (RuntimeException ignored) {
        }
    }

    private void acceptLoop() {
        while (running && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                pool.execute(() -> handleClient(client));
            } catch (IOException e) {
                if (!running) break;
            }
        }
    }

    private void handleClient(Socket sock) {
        try (Socket s = sock) {
            s.setSoTimeout(8000);
            BufferedInputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();

            String reqLine = readLine(in);
            if (reqLine == null || reqLine.isEmpty()) return;
            String[] parts = reqLine.split(" ");
            if (parts.length < 2) return;
            String method = parts[0];
            String fullPath = parts[1];
            String path = fullPath;
            String query = "";
            int q = fullPath.indexOf('?');
            if (q >= 0) {
                path = fullPath.substring(0, q);
                query = fullPath.substring(q + 1);
            }

            int contentLength = 0;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int idx = line.indexOf(':');
                if (idx > 0 && line.substring(0, idx).trim().equalsIgnoreCase("Content-Length")) {
                    try { contentLength = Integer.parseInt(line.substring(idx + 1).trim()); } catch (NumberFormatException ignored) {}
                }
            }

            byte[] bodyBytes = new byte[0];
            if (contentLength > 0 && contentLength < 1024 * 1024) {
                bodyBytes = new byte[contentLength];
                int read = 0;
                while (read < contentLength) {
                    int n = in.read(bodyBytes, read, contentLength - read);
                    if (n < 0) break;
                    read += n;
                }
            }

            if ("GET".equalsIgnoreCase(method)) {
                handleGet(path, query, out);
            } else if ("POST".equalsIgnoreCase(method)) {
                JSONObject body = parseJson(bodyBytes);
                handlePost(path, body, out);
            } else {
                sendJson(out, 405, "{\"ok\":false,\"error\":\"Method not allowed\"}");
            }
        } catch (Exception ignored) {
        }
    }

    private void handleGet(String path, String query, OutputStream out) throws Exception {
        if ("/api/health".equals(path)) {
            sendJson(out, 200, buildHealthJson().toString());
            return;
        }
        if ("/api/apps".equals(path)) {
            JSONObject resp = new JSONObject();
            resp.put("connected", true);
            resp.put("apps", resolveAppsJson());
            sendJson(out, 200, resp.toString());
            return;
        }
        if ("/api/screenshot/latest".equals(path)) {
            byte[] png = latestShotBytes;
            if (png == null || png.length == 0) {
                sendJson(out, 404, "{\"ok\":false,\"error\":\"No screenshot captured yet\"}");
                return;
            }
            boolean dl = query.contains("download=1");
            String extra = dl ? ("Content-Disposition: attachment; filename=\"" + latestShotName + "\"\r\n") : "";
            sendBytes(out, 200, "image/png", png, extra);
            return;
        }

        String assetName;
        String mime;
        if ("/".equals(path) || "/index.html".equals(path)) {
            assetName = "remote/index.html";
            mime = "text/html; charset=utf-8";
        } else if ("/styles.css".equals(path)) {
            assetName = "remote/styles.css";
            mime = "text/css; charset=utf-8";
        } else if ("/app.js".equals(path)) {
            assetName = "remote/app.js";
            mime = "application/javascript; charset=utf-8";
        } else {
            sendJson(out, 404, "{\"ok\":false,\"error\":\"Not found\"}");
            return;
        }

        byte[] asset = readAsset(assetName);
        if (asset == null) {
            sendJson(out, 404, "{\"ok\":false,\"error\":\"Asset missing\"}");
            return;
        }
        sendBytes(out, 200, mime, asset, "");
    }

    private void handlePost(String path, JSONObject body, OutputStream out) throws Exception {
        if ("/api/key".equals(path)) {
            String key = body.optString("key", "").toLowerCase(Locale.US).trim();
            boolean ok = dispatchKey(key);
            JSONObject resp = new JSONObject();
            resp.put("ok", ok);
            if (!ok) resp.put("error", "Could not send key: " + key);
            sendJson(out, ok ? 200 : 400, resp.toString());
            return;
        }
        if ("/api/text".equals(path)) {
            String text = body.optString("text", "");
            boolean enter = body.optBoolean("enter", false);
            boolean ok = dispatchText(text, enter);
            JSONObject resp = new JSONObject();
            resp.put("ok", ok);
            if (!ok) resp.put("error", "Focus a TV search box first or tap Enable Full D-Pad");
            sendJson(out, ok ? 200 : 400, resp.toString());
            return;
        }
        if ("/api/launch".equals(path)) {
            String pkg = body.optString("package", "").trim();
            boolean ok = launchPackage(pkg);
            JSONObject resp = new JSONObject();
            resp.put("ok", ok);
            if (!ok) resp.put("error", "Could not open " + pkg);
            sendJson(out, ok ? 200 : 400, resp.toString());
            return;
        }
        if ("/api/screenshot".equals(path)) {
            byte[] png = captureScreenPng();
            if (png == null || png.length < 64) {
                sendJson(out, 500, "{\"ok\":false,\"error\":\"Screenshot unavailable on DRM/protected screen\"}");
                return;
            }
            String ts = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date());
            String clock = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
            latestShotBytes = png;
            latestShotName = "lumio-tv-" + ts + ".png";
            JSONObject resp = new JSONObject();
            resp.put("ok", true);
            resp.put("filename", latestShotName);
            resp.put("captured_at", clock);
            resp.put("size_kb", Math.round((png.length / 102.4)) / 10.0);
            resp.put("preview_url", "/api/screenshot/latest?t=" + System.currentTimeMillis());
            sendJson(out, 200, resp.toString());
            return;
        }
        if ("/api/launcher/reapply".equals(path)) {
            boolean disableHijackers = body.optBoolean("disable_hijackers", false);
            reapplyHome(disableHijackers);
            JSONObject resp = new JSONObject();
            resp.put("ok", true);
            resp.put("health", buildHealthJson());
            sendJson(out, 200, resp.toString());
            return;
        }
        if ("/api/adb/authorize".equals(path)) {
            // Triggers the one-time Android "Allow USB debugging? Always allow" dialog on TV screen
            pool.execute(() -> localAdb.connect(true));
            JSONObject resp = new JSONObject();
            resp.put("ok", true);
            resp.put("message", "Check your TV screen and tap 'Always allow' once.");
            sendJson(out, 200, resp.toString());
            return;
        }
        sendJson(out, 404, "{\"ok\":false,\"error\":\"Not found\"}");
    }

    @SuppressLint("WakelockTimeout")
    private boolean dispatchKey(String key) {
        if (key.isEmpty()) return false;
        switch (key) {
            case "vol_up":
                if (audio != null) {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI);
                    return true;
                }
                return false;
            case "vol_down":
                if (audio != null) {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI);
                    return true;
                }
                return false;
            case "mute":
                if (audio != null) {
                    audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI);
                    return true;
                }
                return false;
            case "play_pause":
                nowPlaying.poll();
                nowPlaying.togglePlayPause();
                return true;
            case "media_next":
                nowPlaying.poll();
                nowPlaying.skipNext();
                return true;
            case "media_prev":
                nowPlaying.poll();
                nowPlaying.skipPrevious();
                return true;
            case "settings":
                try {
                    Intent i = new Intent(Settings.ACTION_SETTINGS);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                    return true;
                } catch (Exception e) {
                    return localAdb.shell("am start -a android.settings.SETTINGS");
                }
            case "home":
                if (HomeKeyService.performGlobal(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)) {
                    return true;
                }
                try {
                    Intent home = new Intent(Intent.ACTION_MAIN);
                    home.addCategory(Intent.CATEGORY_HOME);
                    home.setPackage(TARGET_LAUNCHER);
                    home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(home);
                    return true;
                } catch (Exception e) {
                    return localAdb.shell("input keyevent KEYCODE_HOME");
                }
            case "back":
                if (HomeKeyService.performGlobal(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)) {
                    return true;
                }
                return localAdb.shell("input keyevent KEYCODE_BACK");
            case "power":
            case "sleep":
                boolean awake = power == null || power.isInteractive();
                if (!awake) {
                    try {
                        @SuppressWarnings("deprecation")
                        PowerManager.WakeLock wl = power.newWakeLock(
                                PowerManager.FULL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP | PowerManager.ON_AFTER_RELEASE,
                                "tvhome:remote_wake");
                        wl.acquire(3000L);
                    } catch (RuntimeException ignored) {}
                    localAdb.shell("input keyevent KEYCODE_WAKEUP");
                    return true;
                }
                if (HomeKeyService.sleepTv()) return true;
                return localAdb.shell("input keyevent KEYCODE_SLEEP");
            default:
                break;
        }

        // D-Pad, OK, Menu, Backspace:
        // 1) Local loopback ADB (hardware-level, works inside Netflix, Prime, SmartTube, Settings, Home)
        String adbCode = ADB_KEYCODES.get(key);
        if (adbCode != null && localAdb.shell("input keyevent " + adbCode)) {
            return true;
        }
        // 2) Direct dispatch into CleanYourTV Home if it is currently in front
        Integer code = KEYCODES.get(key);
        if (code != null && MainActivity.dispatchRemoteKey(code)) {
            return true;
        }
        // 3) Accessibility node focus fallback across apps
        return HomeKeyService.navigateAccessibility(key);
    }

    private boolean dispatchText(String rawText, boolean pressEnter) {
        String cleaned = rawText.trim();
        if (cleaned.isEmpty()) return false;
        StringBuilder esc = new StringBuilder();
        for (int i = 0; i < cleaned.length(); i++) {
            char ch = cleaned.charAt(i);
            if (ch == ' ') esc.append("%s");
            else if ("\\\"'`$&|;<>()[]{}*?!#~".indexOf(ch) >= 0) esc.append('\\').append(ch);
            else if (ch >= 32 && ch <= 126) esc.append(ch);
        }
        String cmd = "input text \"" + esc + "\"" + (pressEnter ? " && input keyevent KEYCODE_ENTER" : "");
        if (localAdb.shell(cmd)) return true;
        return HomeKeyService.setFocusedInputText(cleaned);
    }

    private boolean launchPackage(String pkg) {
        if (pkg.isEmpty() || !pkg.matches("[A-Za-z0-9._]+")) return false;
        PackageManager pm = ctx.getPackageManager();
        Intent intent = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (intent == null) intent = pm.getLaunchIntentForPackage(pkg);
        if (intent != null) {
            try {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                ctx.startActivity(intent);
                return true;
            } catch (Exception ignored) {
            }
        }
        return localAdb.shell("monkey -p " + pkg + " -c android.intent.category.LEANBACK_LAUNCHER 1 || monkey -p " + pkg + " -c android.intent.category.LAUNCHER 1");
    }

    private byte[] captureScreenPng() {
        byte[] nativePng = HomeKeyService.takeScreenPng();
        if (nativePng != null && nativePng.length > 64) return nativePng;
        byte[] adbPng = localAdb.shellBytes("screencap -p", 9000);
        if (adbPng != null && adbPng.length > 8 && (adbPng[0] & 0xFF) == 0x89 && adbPng[1] == 0x50) {
            return adbPng;
        }
        return null;
    }

    private void reapplyHome(boolean disableHijackers) {
        if (disableHijackers) {
            localAdb.shell("pm disable-user --user 0 com.google.android.apps.tv.launcherx");
        }
        localAdb.shell("cmd package set-home-activity com.gathin.tvhome/.MainActivity");
        try {
            Intent home = new Intent(Intent.ACTION_MAIN);
            home.addCategory(Intent.CATEGORY_HOME);
            home.setPackage(TARGET_LAUNCHER);
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(home);
        } catch (Exception ignored) {
        }
    }

    private JSONObject buildHealthJson() throws Exception {
        JSONObject j = new JSONObject();
        PackageManager pm = ctx.getPackageManager();
        Intent homeIntent = new Intent(Intent.ACTION_MAIN);
        homeIntent.addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = pm.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY);
        String homeComp = (ri != null && ri.activityInfo != null)
                ? (ri.activityInfo.packageName + "/" + ri.activityInfo.name)
                : TARGET_LAUNCHER + "/.MainActivity";
        boolean homeOk = homeComp.contains(TARGET_LAUNCHER);
        boolean launcherxEnabled = isPackageEnabled(pm, "com.google.android.apps.tv.launcherx");
        boolean setupwraithEnabled = isPackageEnabled(pm, "com.google.android.tungsten.setupwraith");

        String tvIp = getWifiIp();
        j.put("connected", true);
        j.put("on_tv_server", true);
        j.put("adb_ready", localAdb.isConnected());
        j.put("adb_waiting", localAdb.isWaitingForApproval());
        j.put("target", tvIp + ":" + PORT);
        j.put("lan_url", "http://" + tvIp + ":" + PORT);
        j.put("model", Build.MODEL);
        j.put("android_version", Build.VERSION.RELEASE);
        j.put("sdk", String.valueOf(Build.VERSION.SDK_INT));
        j.put("home_activity", homeComp);
        j.put("home_ok", homeOk);
        j.put("home_hijacked", !homeOk);
        j.put("hijacker", homeOk ? "" : homeComp.split("/")[0]);
        j.put("launcherx_enabled", launcherxEnabled);
        j.put("setupwraith_enabled", setupwraithEnabled);

        NowPlayingHelper.State np = nowPlaying.poll();
        JSONObject npJson = new JSONObject();
        npJson.put("active", np.active);
        npJson.put("playing", np.playing);
        npJson.put("title", np.title);
        npJson.put("artist", np.artist);
        j.put("now_playing", npJson);
        return j;
    }

    private JSONArray resolveAppsJson() throws Exception {
        PackageManager pm = ctx.getPackageManager();
        Set<String> installed = new HashSet<>();
        List<ApplicationInfo> all = pm.getInstalledApplications(0);
        for (ApplicationInfo ai : all) {
            if (ai.enabled) installed.add(ai.packageName);
        }
        JSONArray arr = new JSONArray();
        for (AppSpec spec : CATALOG) {
            String pkg = null;
            for (String c : spec.candidates) {
                if (installed.contains(c)) { pkg = c; break; }
            }
            if (pkg == null) {
                for (String kw : spec.keywords) {
                    for (String p : installed) {
                        if (p.toLowerCase(Locale.US).contains(kw)) { pkg = p; break; }
                    }
                    if (pkg != null) break;
                }
            }
            JSONObject item = new JSONObject();
            item.put("id", spec.id);
            item.put("name", spec.name);
            item.put("group", spec.group);
            item.put("icon", spec.icon);
            item.put("package", pkg == null ? JSONObject.NULL : pkg);
            item.put("installed", pkg != null);
            arr.put(item);
        }
        return arr;
    }

    private static boolean isPackageEnabled(PackageManager pm, String pkg) {
        try {
            return pm.getApplicationInfo(pkg, 0).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    static String getWifiIp() {
        try {
            Enumeration<NetworkInterface> ifaces = NetworkInterface.getNetworkInterfaces();
            if (ifaces == null) return "127.0.0.1";
            for (NetworkInterface nif : Collections.list(ifaces)) {
                if (!nif.isUp() || nif.isLoopback()) continue;
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        String host = addr.getHostAddress();
                        if (host != null && !host.startsWith("169.254.")) return host;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "127.0.0.1";
    }

    private byte[] readAsset(String path) {
        try (InputStream is = ctx.getAssets().open(path)) {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] tmp = new byte[4096];
            int n;
            while ((n = is.read(tmp)) > 0) buf.write(tmp, 0, n);
            return buf.toByteArray();
        } catch (IOException e) {
            return null;
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') break;
            if (b != '\r') buf.write(b);
        }
        if (b == -1 && buf.size() == 0) return null;
        return buf.toString("UTF-8");
    }

    private static JSONObject parseJson(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return new JSONObject();
        try {
            return new JSONObject(new String(bytes, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static void sendJson(OutputStream out, int code, String json) throws IOException {
        sendBytes(out, code, "application/json; charset=utf-8", json.getBytes(StandardCharsets.UTF_8), "");
    }

    private static void sendBytes(OutputStream out, int code, String mime, byte[] data, String extraHeaders) throws IOException {
        String status = code == 200 ? "OK" : (code == 404 ? "Not Found" : (code == 400 ? "Bad Request" : "Error"));
        String hdr = "HTTP/1.1 " + code + " " + status + "\r\n"
                + "Content-Type: " + mime + "\r\n"
                + "Content-Length: " + data.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n"
                + extraHeaders
                + "\r\n";
        out.write(hdr.getBytes(StandardCharsets.US_ASCII));
        out.write(data);
        out.flush();
    }
}
