package com.gathin.tvhome;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Lightweight, zero-API-key live weather fetcher (Open-Meteo + GeoJS approximate IP coordinates,
 * or optional latitude/longitude from config.xml). Refreshes at most every 30 minutes and fails
 * silently when offline without storing or transmitting any personal identifiers.
 */
final class WeatherHelper {

    static final int PRECIP_NONE = 0;
    static final int PRECIP_RAIN = 1;
    static final int PRECIP_SNOW = 2;
    static final int PRECIP_MIST = 3;

    interface Listener {
        void onWeatherUpdated(String badgeText, int precipKind);
    }

    private static final long REFRESH_MS = 30 * 60_000L;

    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private long lastSuccessMs;
    private boolean fetching;
    private double cachedLat = Double.NaN, cachedLon = Double.NaN;

    WeatherHelper(Context context, Listener listener) {
        this.ctx = context.getApplicationContext();
        this.listener = listener;
        try {
            String latStr = ctx.getString(R.string.latitude).trim();
            String lonStr = ctx.getString(R.string.longitude).trim();
            if (!latStr.isEmpty() && !lonStr.isEmpty()) {
                cachedLat = Double.parseDouble(latStr);
                cachedLon = Double.parseDouble(lonStr);
            }
        } catch (Exception ignored) {
        }
    }

    void refreshIfDue() {
        long now = SystemClock.uptimeMillis();
        if (fetching || (lastSuccessMs > 0L && now - lastSuccessMs < REFRESH_MS)) return;
        fetching = true;
        io.execute(() -> {
            try {
                if (Double.isNaN(cachedLat) || Double.isNaN(cachedLon)) {
                    String geo = httpGet("https://get.geojs.io/v1/ip/geo.json");
                    if (geo != null) {
                        JSONObject g = new JSONObject(geo);
                        cachedLat = Double.parseDouble(g.getString("latitude"));
                        cachedLon = Double.parseDouble(g.getString("longitude"));
                    }
                }
                if (Double.isNaN(cachedLat) || Double.isNaN(cachedLon)) return;
                String url = String.format(Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,weather_code",
                        cachedLat, cachedLon);
                String body = httpGet(url);
                if (body == null) return;
                JSONObject cur = new JSONObject(body).optJSONObject("current");
                if (cur == null) return;
                int tempC = (int) Math.round(cur.getDouble("temperature_2m"));
                int code = cur.optInt("weather_code", 0);
                String cond = conditionWord(code);
                int precip = precipFor(code);
                String badge = tempC + "\u00B0 " + cond;
                lastSuccessMs = SystemClock.uptimeMillis();
                main.post(() -> {
                    if (listener != null) listener.onWeatherUpdated(badge, precip);
                });
            } catch (Exception ignored) {
            } finally {
                fetching = false;
            }
        });
    }

    void shutdown() {
        io.shutdownNow();
    }

    private static String httpGet(String spec) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(spec).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);
            conn.setRequestProperty("User-Agent", "LiquidGlassTV/1.0");
            if (conn.getResponseCode() != 200) return null;
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }
            return sb.toString();
        } catch (Exception ignored) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String conditionWord(int wmo) {
        if (wmo == 0) return "CLEAR";
        if (wmo <= 3) return "CLOUDY";
        if (wmo == 45 || wmo == 48) return "MIST";
        if ((wmo >= 51 && wmo <= 67) || (wmo >= 80 && wmo <= 82)) return "RAIN";
        if ((wmo >= 71 && wmo <= 77) || wmo == 85 || wmo == 86) return "SNOW";
        if (wmo >= 95) return "STORM";
        return "CLEAR";
    }

    private static int precipFor(int wmo) {
        if ((wmo >= 51 && wmo <= 67) || (wmo >= 80 && wmo <= 82) || wmo >= 95) return PRECIP_RAIN;
        if ((wmo >= 71 && wmo <= 77) || wmo == 85 || wmo == 86) return PRECIP_SNOW;
        if (wmo == 45 || wmo == 48) return PRECIP_MIST;
        return PRECIP_NONE;
    }
}
