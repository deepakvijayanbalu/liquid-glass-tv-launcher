package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Displays, crossfades, and animates a theme's local wallpaper images while Home is visible:
 * - Living Cinema Camera Drift: imperceptibly slow gimbal figure-8 sway even when idle.
 * - Multi-layer D-pad parallax layered smoothly onto the gimbal drift.
 * - Dynamic Multi-Wallpaper Theme Switcher: cycleNext() crossfades wallpapers + auto-extracts dominant accent.
 */
final class WallpaperPlayer {

    interface AccentListener {
        void onWallpaperChanged(int accentColor, String label);
    }

    private final FrameLayout root;
    private final ImageView image;
    private final ImageView crossfadeImage;
    private final int backgroundColor;
    private final List<File> files;
    private final long interval;
    private final String order;
    private final SharedPreferences preferences;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Random random = new Random();
    private final int width;
    private final Bitmap.Config bitmapConfig;
    private final int height;
    private final int dimColor;
    private final float density;
    private final boolean hudMode;
    private Bitmap current;
    private boolean active;
    private boolean closed;
    private boolean loading;
    private String displayed = "";
    private final TextView caption;
    private final Map<String, String> names;
    private boolean captionAway;
    private final Map<String, Set<String>> moods;
    private final String latitude, longitude;
    private LocalDate sunDay;
    private int[] sun;
    private AccentListener accentListener;

    // Living Cinema Camera Drift + D-pad parallax physics
    private float targetParallaxX, targetParallaxY;
    private float curParallaxX, curParallaxY;
    private float targetScale = 1.08f, curScale = 1.08f;
    private boolean idleMorphed;
    private long lastDriftMs;
    private float driftSec;
    private boolean driftRunning;
    private final Runnable driftTick = new Runnable() {
        @Override
        public void run() {
            if (!driftRunning || !active || closed || image.getParent() == null) return;
            long now = SystemClock.uptimeMillis();
            float dt = Math.min(0.05f, Math.max(0.001f, (now - lastDriftMs) / 1000f));
            lastDriftMs = now;
            driftSec += dt;

            float lerp = Math.min(1f, dt * 4.5f);
            curParallaxX += (targetParallaxX - curParallaxX) * lerp;
            curParallaxY += (targetParallaxY - curParallaxY) * lerp;
            curScale += (targetScale - curScale) * Math.min(1f, dt * 3.0f);

            // Subtle cinema gimbal figure-8 sway (barely perceptible living breath)
            float amp = idleMorphed ? 11f : 7f;
            float gimbalX = (float) Math.sin(driftSec * 0.14f) * amp * density;
            float gimbalY = (float) Math.sin(driftSec * 0.21f + 0.8f) * (amp * 0.62f) * density;

            float tx = curParallaxX + gimbalX;
            float ty = curParallaxY + gimbalY;
            image.setScaleX(curScale);
            image.setScaleY(curScale);
            image.setTranslationX(tx);
            image.setTranslationY(ty);
            if (crossfadeImage.getVisibility() == View.VISIBLE) {
                crossfadeImage.setScaleX(curScale);
                crossfadeImage.setScaleY(curScale);
                crossfadeImage.setTranslationX(tx);
                crossfadeImage.setTranslationY(ty);
            }
            image.postOnAnimation(this);
        }
    };

    WallpaperPlayer(Context context, FrameLayout root, Config config) {
        this.root = root;
        this.hudMode = config.hudMode;
        backgroundColor = config.backgroundColor;
        files = new ArrayList<>(config.wallpapers);
        interval = config.wallpaperRotationMinutes * 60_000L;
        bitmapConfig = config.wallpaperTrueColor ? Bitmap.Config.ARGB_8888 : Bitmap.Config.RGB_565;
        dimColor = config.wallpaperDim > 0 ? (config.wallpaperDim * 255 / 100) << 24 : 0;
        order = config.wallpaperOrder;
        preferences = context.getSharedPreferences("wallpaper_rotation", Context.MODE_PRIVATE);
        moods = config.wallpaperMoods;
        latitude = moods.isEmpty() ? "" : context.getString(R.string.latitude);
        longitude = moods.isEmpty() ? "" : context.getString(R.string.longitude);
        String collection = collectionKey(files);
        if (!collection.equals(preferences.getString("collection", ""))) {
            preferences.edit().putString("collection", collection)
                    .remove("image").remove("changed").apply();
        }
        DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        width = metrics.widthPixels;
        height = metrics.heightPixels;
        density = metrics.density;
        image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        crossfadeImage = new ImageView(context);
        crossfadeImage.setScaleType(ImageView.ScaleType.CENTER_CROP);
        crossfadeImage.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        crossfadeImage.setVisibility(View.GONE);
        names = config.wallpaperCaptions && config.wallpaperEnabled && !files.isEmpty()
                ? WallpaperCaptions.read(files.get(0).getParentFile()) : Collections.emptyMap();
        caption = names.isEmpty() ? null : makeCaption(context, root);
        if (config.wallpaperEnabled && !files.isEmpty()) {
            root.addView(image, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            root.addView(crossfadeImage, 1, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            showFirst();
        }
    }

    void setAccentListener(AccentListener listener) {
        this.accentListener = listener;
    }

    int count() {
        return files.size();
    }

    String currentName() {
        return displayed;
    }

    /** Cycles smoothly to the next untouched 4K wallpaper and auto-syncs the Liquid Glass accent color. */
    void cycleNext() {
        if (closed || loading || files.size() < 2) return;
        int curIdx = -1;
        for (int i = 0; i < files.size(); i++) {
            if (files.get(i).getName().equals(displayed)) { curIdx = i; break; }
        }
        final File next = files.get((curIdx + 1) % files.size());
        loading = true;
        decoder.execute(() -> {
            DecodedResult res = decodeWithAccent(next);
            root.post(() -> {
                loading = false;
                if (closed || res == null || res.bitmap == null) {
                    if (res != null && res.bitmap != null) res.bitmap.recycle();
                    return;
                }
                crossfadeTo(res.bitmap);
                displayed = next.getName();
                showCaption(true);
                preferences.edit().putString("image", displayed)
                        .putLong("changed", System.currentTimeMillis()).apply();
                if (accentListener != null) {
                    accentListener.onWallpaperChanged(res.accentColor, prettyName(displayed));
                }
            });
        });
    }

    /** Returns the accent color matching the currently active wallpaper (called on initial boot). */
    int currentAccentOr(int fallback) {
        int curated = curatedAccent(displayed);
        return curated != 0 ? curated : fallback;
    }

    private void showFirst() {
        String previous = preferences.getString("image", "");
        List<File> playable = playable();
        File first = WallpaperRotation.find(playable, previous);
        if (first == null) first = WallpaperRotation.pick(playable, previous, order, random);
        while (first != null) {
            Bitmap bitmap = decode(first);
            if (bitmap != null) {
                show(bitmap);
                root.setBackground(null);
                displayed = first.getName();
                showCaption(false);
                if (!displayed.equals(previous)) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
                return;
            }
            files.remove(first);
            playable = playable();
            first = WallpaperRotation.pick(playable, previous, order, random);
        }
    }

    void start() {
        active = true;
        update();
        if (hudMode && !driftRunning && image.getParent() != null) {
            driftRunning = true;
            lastDriftMs = SystemClock.uptimeMillis();
            image.removeCallbacks(driftTick);
            image.postOnAnimation(driftTick);
        }
    }

    void stop() {
        active = false;
        driftRunning = false;
        image.removeCallbacks(driftTick);
    }

    /** Multi-layer parallax drift for the full-screen wallpaper as D-pad focus moves across the grid. */
    void setParallax(float normX, float normY, float density) {
        if (image.getParent() == null) return;
        targetParallaxX = -normX * 20f * density;
        targetParallaxY = -normY * 11f * density;
        if (!idleMorphed) targetScale = 1.08f;
    }

    /** Smoothly zooms and centers the wallpaper during the in-place idle screensaver morph. */
    void setIdleMorph(boolean idle) {
        idleMorphed = idle;
        if (image.getParent() == null) return;
        if (idle) {
            targetParallaxX = 0f;
            targetParallaxY = 0f;
            targetScale = 1.13f;
        } else {
            targetScale = 1.08f;
        }
    }

    void releaseForMemoryPressure() {
        if (current == null) return;
        image.setImageDrawable(null);
        crossfadeImage.setImageDrawable(null);
        crossfadeImage.setVisibility(View.GONE);
        current = null;
        displayed = "";
        root.setBackgroundColor(backgroundColor);
    }

    private List<File> playable() {
        if (moods.isEmpty()) return files;
        LocalDateTime now = LocalDateTime.now();
        if (!now.toLocalDate().equals(sunDay)) {
            sunDay = now.toLocalDate();
            sun = WallpaperMood.sun(sunDay, latitude, longitude, ZoneId.systemDefault());
        }
        return WallpaperMood.select(files, moods, WallpaperMood.timeOfDay(now.getHour() * 60 + now.getMinute(), sun[0], sun[1]));
    }

    void close() {
        active = false;
        closed = true;
        driftRunning = false;
        image.removeCallbacks(driftTick);
        decoder.shutdownNow();
    }

    void update() {
        if (!active || closed || loading || files.isEmpty() || interval <= 0L) return;
        String previous = preferences.getString("image", "");
        List<File> playable = playable();
        File selected = WallpaperRotation.find(playable, previous);
        long changed = preferences.getLong("changed", 0);
        if (selected == null || WallpaperRotation.due(changed, System.currentTimeMillis(), interval)) {
            selected = WallpaperRotation.pick(playable, previous, order, random);
        }
        if (selected == null || selected.getName().equals(displayed)) return;
        File next = selected;
        loading = true;
        decoder.execute(() -> {
            DecodedResult res = decodeWithAccent(next);
            root.post(() -> {
                loading = false;
                if (closed || !active) {
                    if (res != null && res.bitmap != null) res.bitmap.recycle();
                    return;
                }
                if (res == null || res.bitmap == null) {
                    files.remove(next);
                    Log.w("TvHome.Wallpaper", "Skipping unreadable image: " + next.getName());
                    update();
                    return;
                }
                crossfadeTo(res.bitmap);
                displayed = next.getName();
                showCaption(true);
                if (!displayed.equals(previous) || changed == 0) {
                    preferences.edit().putString("image", displayed)
                            .putLong("changed", System.currentTimeMillis()).apply();
                }
                if (accentListener != null) {
                    accentListener.onWallpaperChanged(res.accentColor, prettyName(displayed));
                }
            });
        });
    }

    private void crossfadeTo(Bitmap nextBitmap) {
        if (current == null) {
            show(nextBitmap);
            return;
        }
        final Bitmap old = current;
        current = nextBitmap;
        crossfadeImage.animate().cancel();
        crossfadeImage.setImageBitmap(nextBitmap);
        crossfadeImage.setAlpha(0f);
        crossfadeImage.setVisibility(View.VISIBLE);
        crossfadeImage.animate().alpha(1f).setDuration(520L)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f))
                .withEndAction(() -> {
                    image.setImageBitmap(nextBitmap);
                    crossfadeImage.setVisibility(View.GONE);
                    crossfadeImage.setImageDrawable(null);
                    if (old != null && old != nextBitmap) image.postDelayed(old::recycle, 500);
                }).start();
    }

    private static final class DecodedResult {
        final Bitmap bitmap;
        final int accentColor;
        DecodedResult(Bitmap b, int c) { this.bitmap = b; this.accentColor = c; }
    }

    private DecodedResult decodeWithAccent(File file) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            int w = options.outWidth, h = options.outHeight;
            if (w <= 0 || h <= 0) return null;
            int sample = WallpaperSize.sampleSize(w, h, this.width, this.height);
            if (!WallpaperSize.accepted(w / sample, h / sample)) return null;
            options.inJustDecodeBounds = false;
            options.inSampleSize = sample;
            int[] scale = WallpaperSize.coverScale(w / sample, h / sample, this.width, this.height);
            if (scale != null) {
                options.inScaled = true;
                options.inDensity = scale[0];
                options.inTargetDensity = scale[1];
            }
            options.inPreferredConfig = bitmapConfig;
            options.inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB);
            options.inMutable = dimColor != 0;
            Bitmap decoded = BitmapFactory.decodeFile(file.getPath(), options);
            if (decoded == null) return null;
            int accent = curatedAccent(file.getName());
            if (accent == 0) accent = extractDominantVivid(decoded);
            if (dimColor != 0) new Canvas(decoded).drawColor(dimColor);
            Bitmap gpu = decoded.copy(Bitmap.Config.HARDWARE, false);
            if (gpu != null) {
                decoded.recycle();
                return new DecodedResult(gpu, accent);
            }
            return new DecodedResult(decoded, accent);
        } catch (Exception | OutOfMemoryError failure) {
            return null;
        }
    }

    private static int curatedAccent(String name) {
        if (name == null) return 0;
        String lower = name.toLowerCase(Locale.US);
        if (lower.contains("focus")) return 0xFFE50914;
        if (lower.contains("vice")) return 0xFFFF2AA8;
        return 0;
    }

    private static String prettyName(String filename) {
        if (filename == null || filename.isEmpty()) return "Wallpaper";
        String s = filename.replaceFirst("^[0-9]+[-_ ]*", "").replaceFirst("\\.[^.]+$", "");
        s = s.replace('-', ' ').replace('_', ' ').trim();
        return s.isEmpty() ? filename : s.toUpperCase(Locale.US);
    }

    /** Samples a 36x20 grid across the decoded wallpaper to find its boldest signature accent color. */
    private static int extractDominantVivid(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        if (w <= 0 || h <= 0) return 0xFFE50914;
        float[] weight = new float[12];
        float[][] sum = new float[12][3];
        float[] hsv = new float[3];
        int stepX = Math.max(1, w / 36);
        int stepY = Math.max(1, h / 20);
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                int p = bmp.getPixel(x, y);
                Color.colorToHSV(p, hsv);
                if (hsv[1] < 0.42f || hsv[2] < 0.25f) continue;
                int bin = ((int) (hsv[0] / 30f)) % 12;
                float wt = hsv[1] * hsv[1] * hsv[2];
                weight[bin] += wt;
                sum[bin][0] += Color.red(p) * wt;
                sum[bin][1] += Color.green(p) * wt;
                sum[bin][2] += Color.blue(p) * wt;
            }
        }
        int best = -1;
        float bestW = 0f;
        for (int i = 0; i < 12; i++) {
            if (weight[i] > bestW) { bestW = weight[i]; best = i; }
        }
        if (best < 0 || bestW < 0.5f) return 0xFFE50914;
        int col = Color.rgb((int) (sum[best][0] / bestW), (int) (sum[best][1] / bestW), (int) (sum[best][2] / bestW));
        Color.colorToHSV(col, hsv);
        hsv[1] = Math.max(hsv[1], 0.78f);
        hsv[2] = Math.max(hsv[2], 0.85f);
        return Color.HSVToColor(hsv);
    }

    private static TextView makeCaption(Context context, FrameLayout root) {
        float dp = context.getResources().getDisplayMetrics().density;
        TextView text = new TextView(context);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        text.setTextColor(0xD9FFFFFF);
        text.setShadowLayer(6 * dp, 0, dp, 0xCC000000);
        int pad = Math.round(8 * dp);
        text.setPadding(pad, pad, pad, pad);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setMaxWidth(Math.round(520 * dp) + 2 * pad);
        text.setFocusable(false);
        text.setAlpha(0f);
        try {
            text.setTypeface(UiFont.get(context, R.string.font_regular));
        } catch (Exception ignored) {
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        params.topMargin = Math.round(137 * dp) - pad;
        params.setMarginEnd(Math.round(62 * dp) - pad);
        FrameLayout holder = new FrameLayout(context);
        holder.addView(text, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(holder, params);
        return text;
    }

    void scrolledAway(boolean away) {
        if (caption == null || away == captionAway) return;
        captionAway = away;
        View holder = (View) caption.getParent();
        holder.animate().cancel();
        holder.animate().alpha(away ? 0f : 1f).setDuration(away ? 150 : 300).start();
    }

    private void showCaption(boolean fade) {
        if (caption == null) return;
        String name = names.get(displayed);
        caption.animate().cancel();
        if (name == null) {
            caption.setAlpha(0f);
            return;
        }
        caption.setContentDescription(name);
        if (!fade || caption.getAlpha() == 0f) {
            caption.setText(name);
            caption.setAlpha(1f);
            return;
        }
        caption.animate().alpha(0f).setDuration(250).withEndAction(() -> {
            caption.setText(name);
            caption.animate().alpha(1f).setDuration(350).start();
        }).start();
    }

    private static String collectionKey(List<File> images) {
        StringBuilder key = new StringBuilder();
        for (File file : images) key.append(file.getName()).append(':').append(file.length()).append(';');
        return key.toString();
    }

    private void show(Bitmap bitmap) {
        Bitmap old = current;
        current = bitmap;
        root.setBackground(null);
        image.setImageBitmap(bitmap);
        if (old != null && old != bitmap) image.postDelayed(old::recycle, 500);
    }

    private Bitmap decode(File file) {
        DecodedResult res = decodeWithAccent(file);
        return res == null ? null : res.bitmap;
    }
}
