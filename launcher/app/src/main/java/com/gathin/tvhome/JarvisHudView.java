package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateFormat;
import android.util.AttributeSet;
import android.view.View;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * 2026 Fluid Liquid-Glass spatial canvas & living widgets:
 * - Corner Shadow Clock (subtle rotating architectural shadow by real hour of day).
 * - Sound-Reactive Edge Breathing (outer 3px perimeter vignette pulsing softly on low-frequency beats).
 * - Glass Sleep Timer countdown arc wrapped along the Clock card rim + remaining badge.
 * - Live Now Playing floating pill + Spinning Dark-Glass Vinyl Music Screensaver during idle morph.
 * - Smooth dynamic accent crossfade when switching wallpapers on the fly.
 */
public class JarvisHudView extends View {

    private static final String[] WEEK_LETTERS = {"M", "T", "W", "T", "F", "S", "S"};
    private static final DateTimeFormatter MONTH_YEAR_FMT = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US);
    private static final DateTimeFormatter WEEKDAY_FMT = DateTimeFormatter.ofPattern("EEEE", Locale.US);
    private static final int MOTE_COUNT = 26;

    private final float density;
    private final AudioManager audioManager;
    private boolean active;
    private boolean running;

    private int baseAccentRgb = 0xE50914;
    private float curR = 229f, curG = 9f, curB = 20f;
    private float tgtR = 229f, tgtG = 9f, tgtB = 20f;

    private long lastFrameMs;
    private float elapsedSec;
    private float bootAlpha = 1f;

    // Fluid focus & optical light physics
    private float targetSpotX = Float.NaN;
    private float fluidSpotX = Float.NaN;
    private float fluidSpotVelX;
    private float focusRowCenterY = Float.NaN;
    private float lightBiasX;
    private float targetLightBiasX;
    private float focusUpMix;
    private float targetFocusUpMix;

    // Smooth in-place idle screensaver morph (0 = normal Home, 1 = full ambient showcase / Vinyl)
    private float idleMorph;
    private float targetIdleMorph;
    private float vinylAngleDeg;

    // Sound-reactive edge breathing + Live Now Playing metadata
    private long lastAudioPollMs;
    private boolean musicPlaying;
    private float audioBreathMix;
    private boolean mediaActive;
    private String mediaTitle = "";
    private String mediaArtist = "";
    private Bitmap mediaArt;
    private BitmapShader mediaArtShader;
    private final Matrix artMatrix = new Matrix();

    // Glass Sleep Timer countdown (remaining & total ms)
    private long sleepEndUptimeMs;
    private long sleepTotalMs;

    // Live Local Weather inside Clock card + weather-reactive rain/snow/mist particles
    private String weatherBadge = "";
    private int weatherPrecip = WeatherHelper.PRECIP_NONE;

    // Liquid-mercury caption morph
    private String targetLabel = "";
    private String targetSub = "";
    private float labelFade = 1f;
    private float labelDriftY;
    private float barWidthPx;
    private float targetBarWidthPx;

    private boolean netOnline = true;
    private boolean vpnActive;
    private String clockFormat = "system";
    private boolean multiRow;
    private float targetScrollOffsetPx;
    private float displayScrollOffsetPx;
    private float captionY;

    private final float[] mx = new float[MOTE_COUNT];
    private final float[] my = new float[MOTE_COUNT];
    private final float[] mvy = new float[MOTE_COUNT];
    private final float[] mphase = new float[MOTE_COUNT];
    private final float[] msize = new float[MOTE_COUNT];
    private final float[] malpha = new float[MOTE_COUNT];
    private boolean motesInit;

    private Typeface tfBold;
    private Typeface tfMedium;
    private Typeface tfLight;

    private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edgeBreathPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardSpecPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cardStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint timePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint colonPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dayNumPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint appNamePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint appSubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final RectF cardRect = new RectF();
    private final RectF pillRect = new RectF();
    private final RectF nowPlayingRect = new RectF();

    private int cachedW, cachedH;
    private float cardW, cardH, cardR;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            stepFluid();
            invalidate();
            postOnAnimation(this);
        }
    };

    public JarvisHudView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        audioManager = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            tfBold = context.getResources().getFont(R.font.space_bold);
            tfMedium = context.getResources().getFont(R.font.space_medium);
            tfLight = context.getResources().getFont(R.font.space_light);
        } else {
            tfBold = Typeface.create("sans-serif", Typeface.BOLD);
            tfMedium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
            tfLight = Typeface.create("sans-serif-light", Typeface.NORMAL);
        }

        cardFillPaint.setStyle(Paint.Style.FILL);
        cardSpecPaint.setStyle(Paint.Style.FILL);
        cardStrokePaint.setStyle(Paint.Style.STROKE);
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        orbPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        edgeBreathPaint.setStyle(Paint.Style.STROKE);

        timePaint.setTypeface(tfBold);
        timePaint.setLetterSpacing(-0.04f);
        colonPaint.setTypeface(tfBold);
        colonPaint.setTextAlign(Paint.Align.CENTER);
        badgePaint.setTypeface(tfMedium);
        badgePaint.setTextAlign(Paint.Align.CENTER);
        badgePaint.setLetterSpacing(0.14f);
        dayNumPaint.setTypeface(tfBold);
        dayNumPaint.setTextAlign(Paint.Align.LEFT);
        dayNumPaint.setLetterSpacing(-0.03f);
        subPaint.setTypeface(tfMedium);
        subPaint.setTextAlign(Paint.Align.LEFT);
        subPaint.setLetterSpacing(0.16f);
        appNamePaint.setTypeface(tfMedium);
        appNamePaint.setTextAlign(Paint.Align.CENTER);
        appNamePaint.setLetterSpacing(0.24f);
        appSubPaint.setTypeface(tfLight);
        appSubPaint.setTextAlign(Paint.Align.CENTER);
        appSubPaint.setLetterSpacing(0.12f);
    }

    public void configure(boolean enabled, int accentColor) {
        active = enabled;
        baseAccentRgb = accentColor & 0xFFFFFF;
        curR = tgtR = (baseAccentRgb >> 16) & 0xFF;
        curG = tgtG = (baseAccentRgb >> 8) & 0xFF;
        curB = tgtB = baseAccentRgb & 0xFF;
        setVisibility(enabled ? VISIBLE : GONE);
        if (enabled && cachedW > 0) rebuildStaticShaders();
        invalidate();
    }

    /** Smoothly shifts the theme base accent when switching wallpapers dynamically. */
    public void setBaseAccentSmooth(int accentColor) {
        baseAccentRgb = accentColor & 0xFFFFFF;
        tgtR = (baseAccentRgb >> 16) & 0xFF;
        tgtG = (baseAccentRgb >> 8) & 0xFF;
        tgtB = baseAccentRgb & 0xFF;
        if (cachedW > 0) rebuildStaticShaders();
    }

    public void setClockFormat(String format) {
        clockFormat = format == null ? "system" : format;
        if (active) invalidate();
    }

    public void setMultiRow(boolean multi) {
        if (multiRow == multi) return;
        multiRow = multi;
        if (cachedW > 0 && cachedH > 0) layoutWidget(cachedW, cachedH);
    }

    public void onGridScrolled(int verticalScrollPx) {
        targetScrollOffsetPx = Math.max(0, verticalScrollPx);
        if (targetScrollOffsetPx == 0f && displayScrollOffsetPx > 260f * density) {
            displayScrollOffsetPx = 140f * density;
        }
    }

    public void setIdleMorph(boolean idle) {
        targetIdleMorph = idle ? 1f : 0f;
    }

    /** Updates live Now Playing metadata for the floating pill & Spinning Dark-Glass Vinyl screensaver. */
    public void setNowPlaying(boolean activeNow, boolean playing, String title, String artist, Bitmap art) {
        mediaActive = activeNow;
        if (playing) musicPlaying = true;
        mediaTitle = title == null ? "" : title;
        mediaArtist = artist == null ? "" : artist;
        if (art != mediaArt) {
            mediaArt = art;
            mediaArtShader = (art != null && !art.isRecycled())
                    ? new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) : null;
        }
    }

    /** Configures the Glass Sleep Timer countdown arc on the clock card (0 clears it). */
    public void setSleepTimer(long endUptimeMs, long totalMs) {
        sleepEndUptimeMs = endUptimeMs;
        sleepTotalMs = totalMs;
        invalidate();
    }

    /** Updates live local temperature/condition badge and weather-reactive precipitation particles. */
    public void setWeather(String badgeText, int precipKind) {
        weatherBadge = badgeText == null ? "" : badgeText.trim().toUpperCase(Locale.US);
        weatherPrecip = precipKind;
        invalidate();
    }

    public int setFocusedPalette(int appColor) {
        int blended = appColor == 0 ? baseAccentRgb : mixRgb(baseAccentRgb, appColor & 0xFFFFFF, 0.30f);
        tgtR = (blended >> 16) & 0xFF;
        tgtG = (blended >> 8) & 0xFF;
        tgtB = blended & 0xFF;
        return 0xFF000000 | blended;
    }

    public void start() {
        if (!active || running) return;
        running = true;
        lastFrameMs = SystemClock.uptimeMillis();
        removeCallbacks(tick);
        postOnAnimation(tick);
    }

    public void stop() {
        running = false;
        removeCallbacks(tick);
    }

    public void playBootAnimation() {
        if (!active) return;
        bootAlpha = 0f;
    }

    public void onFocusTarget(float x, float topY, float bottomY, String label, String pkg,
                              int slotIndex, int totalSlots, int direction) {
        if (!active) return;
        targetFocusUpMix = 0f;
        targetSpotX = x;
        focusRowCenterY = (topY + bottomY) * 0.5f;
        if (Float.isNaN(fluidSpotX)) fluidSpotX = x;
        if (cachedW > 0) targetLightBiasX = clamp((x / cachedW - 0.5f) * 2f, -1f, 1f);

        String nextLabel = label == null ? "" : label.trim().toUpperCase(Locale.US);
        String nextSub = buildAppSubtitle(pkg, slotIndex, totalSlots);
        if (!nextLabel.equals(targetLabel) || !nextSub.equals(targetSub)) {
            targetLabel = nextLabel;
            targetSub = nextSub;
            labelFade = 0.25f;
            labelDriftY = 5f * density;
            appNamePaint.setTextSize((multiRow ? 13f : 14f) * density);
            targetBarWidthPx = Math.min(82f * density, Math.max(26f * density, appNamePaint.measureText(targetLabel) * 0.56f));
            if (barWidthPx <= 0f) barWidthPx = targetBarWidthPx;
        }
    }

    public void updateLiveTargetPosition(float x, float topY, float bottomY) {
        if (!active || targetFocusUpMix > 0.5f) return;
        targetSpotX = x;
        focusRowCenterY = (topY + bottomY) * 0.5f;
        if (Float.isNaN(fluidSpotX)) fluidSpotX = x;
        if (cachedW > 0) targetLightBiasX = clamp((x / cachedW - 0.5f) * 2f, -1f, 1f);
    }

    public void onTopControlFocused(float x, float y, String label) {
        if (!active) return;
        targetFocusUpMix = 1f;
        targetSpotX = x;
        if (Float.isNaN(fluidSpotX)) fluidSpotX = x;
        if (cachedW > 0) targetLightBiasX = clamp((x / cachedW - 0.5f) * 2f, -1f, 1f);

        String nextLabel = label == null || label.trim().isEmpty() ? "SETTINGS" : label.trim().toUpperCase(Locale.US);
        String nextSub;
        if (nextLabel.contains("VPN")) nextSub = vpnActive ? "SURFSHARK TUNNEL ACTIVE" : "PRESS OK TO OPEN SURFSHARK";
        else if (nextLabel.contains("INPUT")) nextSub = "SWITCH HDMI & TV SOURCES";
        else if (nextLabel.contains("SLEEP")) nextSub = "AUTO-STANDBY COUNTDOWN TIMER";
        else if (nextLabel.contains("NIGHT")) nextSub = "CINEMA OLED DIMMER TOGGLE";
        else if (nextLabel.contains("WALLPAPER") || nextLabel.contains("THEME")) nextSub = "SWITCH 4K WALLPAPER & AUTO-SYNC THEME";
        else if (nextLabel.contains("BLUETOOTH") || nextLabel.contains("AUDIO")) nextSub = "BLUETOOTH AUDIO OUTPUT & BATTERY";
        else if (nextLabel.contains("PLAYING")) nextSub = "OK PLAY/PAUSE · HOLD TO SKIP TRACK";
        else nextSub = "SYSTEM & LAUNCHER CONTROLS";

        if (!nextLabel.equals(targetLabel)) {
            targetLabel = nextLabel;
            targetSub = nextSub;
            labelFade = 0.25f;
            labelDriftY = -4f * density;
            appNamePaint.setTextSize((multiRow ? 13f : 14f) * density);
            targetBarWidthPx = Math.min(82f * density, Math.max(26f * density, appNamePaint.measureText(targetLabel) * 0.56f));
            if (barWidthPx <= 0f) barWidthPx = targetBarWidthPx;
        }
    }

    public void onLaunchPulse(String label) {}
    public void updateTelemetry(int cpu, long memUsedMb, long memTotalMb, long freeBytes, long totalBytes) {}

    public void updateNetwork(boolean online, boolean vpn, int signalBars, String label) {
        netOnline = online;
        vpnActive = vpn;
    }

    private String buildAppSubtitle(String pkg, int slotIndex, int totalSlots) {
        long when = LastOpened.get(getContext(), pkg);
        if (when > 0L) {
            return ("LAST OPENED " + LastOpened.describe(getContext(), when)).toUpperCase(Locale.US);
        }
        return String.format(Locale.US, "DOCK  ·  %02d OF %02d", Math.max(1, slotIndex + 1), Math.max(1, totalSlots));
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cachedW = w;
        cachedH = h;
        if (!motesInit && w > 0 && h > 0) initMotes(w, h);
        layoutWidget(w, h);
    }

    private void initMotes(int w, int h) {
        motesInit = true;
        long seed = 0x71CE01L;
        for (int i = 0; i < MOTE_COUNT; i++) {
            seed = seed * 1103515245L + 12345L;
            mx[i] = ((seed >>> 16) & 0xFFFF) / 65535f * w;
            seed = seed * 1103515245L + 12345L;
            my[i] = ((seed >>> 16) & 0xFFFF) / 65535f * h;
            seed = seed * 1103515245L + 12345L;
            mvy[i] = (7f + (((seed >>> 16) & 0xFFFF) / 65535f) * 12f) * density;
            seed = seed * 1103515245L + 12345L;
            mphase[i] = (((seed >>> 16) & 0xFFFF) / 65535f) * 6.28f;
            seed = seed * 1103515245L + 12345L;
            msize[i] = (1.0f + (((seed >>> 16) & 0xFFFF) / 65535f) * 1.8f) * density;
            seed = seed * 1103515245L + 12345L;
            malpha[i] = 0.12f + (((seed >>> 16) & 0xFFFF) / 65535f) * 0.22f;
        }
    }

    private void layoutWidget(int w, int h) {
        if (multiRow) {
            cardW = Math.min(w * 0.44f, 418f * density);
            cardH = 128f * density;
            cardR = 26f * density;
            float cx = w * 0.50f;
            float cy = 92f * density;
            cardRect.set(cx - cardW * 0.5f, cy - cardH * 0.5f, cx + cardW * 0.5f, cy + cardH * 0.5f);
            captionY = 186f * density;
        } else {
            cardW = Math.min(w * 0.56f, 520f * density);
            cardH = 172f * density;
            cardR = 32f * density;
            float cx = w * 0.50f;
            float cy = h * 0.34f;
            cardRect.set(cx - cardW * 0.5f, cy - cardH * 0.5f, cx + cardW * 0.5f, cy + cardH * 0.5f);
            captionY = h * 0.642f;
        }
        if (Float.isNaN(fluidSpotX)) fluidSpotX = w * 0.50f;
        if (Float.isNaN(targetSpotX)) targetSpotX = w * 0.50f;
        if (Float.isNaN(focusRowCenterY)) focusRowCenterY = h * 0.65f;
        rebuildStaticShaders();
    }

    private void rebuildStaticShaders() {
        if (cachedW <= 0 || cachedH <= 0) return;
        int deepTop = mixRgb(0x110506, baseAccentRgb, 0.14f);
        int deepBot = mixRgb(0x070304, baseAccentRgb, 0.05f);
        cardFillPaint.setShader(new LinearGradient(
                cardRect.left, cardRect.top, cardRect.left, cardRect.bottom,
                argb(0xD2, deepTop), argb(0xC6, deepBot),
                Shader.TileMode.CLAMP));
    }

    private void stepFluid() {
        long now = SystemClock.uptimeMillis();
        float dt = Math.min(0.05f, Math.max(0.001f, (now - lastFrameMs) / 1000f));
        lastFrameMs = now;
        elapsedSec += dt;

        if (bootAlpha < 1f) bootAlpha = Math.min(1f, bootAlpha + dt * 2.4f);

        float colorLerp = Math.min(1f, dt * 4.8f);
        curR += (tgtR - curR) * colorLerp;
        curG += (tgtG - curG) * colorLerp;
        curB += (tgtB - curB) * colorLerp;

        if (Math.abs(targetScrollOffsetPx - displayScrollOffsetPx) < 0.8f) {
            displayScrollOffsetPx = targetScrollOffsetPx;
        } else {
            displayScrollOffsetPx += (targetScrollOffsetPx - displayScrollOffsetPx) * Math.min(1f, dt * 14f);
        }

        float idleSpeed = targetIdleMorph > idleMorph ? 2.2f : 5.5f;
        idleMorph += (targetIdleMorph - idleMorph) * Math.min(1f, dt * idleSpeed);

        if (audioManager != null && now - lastAudioPollMs >= 900L) {
            lastAudioPollMs = now;
            musicPlaying = audioManager.isMusicActive();
        }
        boolean anyMusic = musicPlaying || mediaActive;
        float targetAudio = anyMusic ? 1f : 0f;
        audioBreathMix += (targetAudio - audioBreathMix) * Math.min(1f, dt * 3.0f);

        if (idleMorph > 0.05f && anyMusic) {
            vinylAngleDeg = (vinylAngleDeg + dt * 20f) % 360f;
        }

        if (!Float.isNaN(targetSpotX) && !Float.isNaN(fluidSpotX)) {
            float acc = (targetSpotX - fluidSpotX) * 42f - fluidSpotVelX * 12.2f;
            fluidSpotVelX += acc * dt;
            fluidSpotX += fluidSpotVelX * dt;
        }

        float smooth = Math.min(1f, dt * 6.5f);
        lightBiasX += (targetLightBiasX - lightBiasX) * smooth;
        focusUpMix += (targetFocusUpMix - focusUpMix) * Math.min(1f, dt * 5.5f);

        labelFade += (1f - labelFade) * Math.min(1f, dt * 9f);
        labelDriftY += (0f - labelDriftY) * Math.min(1f, dt * 10f);
        barWidthPx += (targetBarWidthPx - barWidthPx) * Math.min(1f, dt * 11f);

        if (motesInit && cachedW > 0 && cachedH > 0) {
            boolean isRain = weatherPrecip == WeatherHelper.PRECIP_RAIN;
            float speedMul = isRain ? 14f : (weatherPrecip == WeatherHelper.PRECIP_SNOW ? 1.8f : 1.0f);
            for (int i = 0; i < MOTE_COUNT; i++) {
                my[i] += mvy[i] * speedMul * dt;
                if (isRain) {
                    mx[i] -= 28f * density * dt;
                } else {
                    mx[i] += (float) Math.sin(elapsedSec * 0.7f + mphase[i]) * 6f * density * dt;
                }
                if (my[i] > cachedH + 14f * density) my[i] = -14f * density;
                if (mx[i] < 0f) mx[i] += cachedW;
                if (mx[i] > cachedW) mx[i] -= cachedW;
            }
        }
    }

    @Override
    protected void onDraw(Canvas c) {
        if (!active || cachedW <= 0 || cachedH <= 0) return;
        float alpha = bootAlpha * bootAlpha * (3f - 2f * bootAlpha);

        LocalTime nowTime = LocalTime.now();
        int mins = nowTime.getHour() * 60 + nowTime.getMinute();
        boolean afterSunset = (mins >= 18 * 60 + 30) || (mins < 6 * 60);
        float dimFactor = afterSunset ? 0.94f : 1.0f;

        int r = Math.max(0, Math.min(255, Math.round(curR)));
        int g = Math.max(0, Math.min(255, Math.round(curG)));
        int b = Math.max(0, Math.min(255, Math.round(curB)));
        int activeRgb = (r << 16) | (g << 8) | b;
        if (afterSunset) activeRgb = mixRgb(activeRgb, 0xFF4B2B, 0.10f);
        int brightRgb = mixRgb(activeRgb, 0xFFFFFF, 0.58f);
        int softRgb = mixRgb(activeRgb, 0xFFFFFF, 0.68f);
        int wineRgb = mixRgb(0x000000, activeRgb, 0.44f);

        float scrollFade = multiRow ? clamp(1f - displayScrollOffsetPx / (115f * density), 0f, 1f) : 1f;
        float scrollShiftY = multiRow ? -displayScrollOffsetPx * 0.40f : 0f;

        // 1. Corner Shadow Clock
        drawCornerShadowClock(c, alpha, nowTime);

        // 2. Subtle edge chromatic aura
        drawFlowingLiquidLight(c, alpha * dimFactor, activeRgb, brightRgb, wineRgb);

        // 3. Delicate drifting ambient motes
        drawAmbientMotes(c, alpha * dimFactor, activeRgb, brightRgb);

        // 4. Floating Clock & Calendar Liquid Glass Widget (+ Sleep Timer countdown arc)
        float widgetVis = Math.max(idleMorph, scrollFade);
        if (widgetVis > 0.01f) {
            c.save();
            float morphScale = 1f + idleMorph * (musicPlaying || mediaActive ? 0.04f : 0.16f);
            float morphY = idleMorph * (musicPlaying || mediaActive ? 6f : 20f) * density + scrollShiftY * (1f - idleMorph);
            c.translate(0f, morphY);
            c.scale(morphScale, morphScale, cardRect.centerX(), cardRect.top);
            drawLiquidGlassWidget(c, alpha * widgetVis * dimFactor, nowTime, activeRgb, brightRgb, softRgb);
            c.restore();

            float capAlpha = alpha * scrollFade * (1f - idleMorph);
            if (!targetLabel.isEmpty() && capAlpha > 0.01f) {
                c.save();
                c.translate(0f, scrollShiftY);
                drawFocusedAppCaption(c, capAlpha * dimFactor, activeRgb, brightRgb, softRgb);
                c.restore();
            }

            // Live Now Playing compact pill on top-left when background music/SmartTube is playing
            float npAlpha = alpha * scrollFade * (1f - idleMorph);
            if ((mediaActive || musicPlaying) && npAlpha > 0.02f) {
                drawNowPlayingPill(c, npAlpha * dimFactor, activeRgb, brightRgb, softRgb);
            }
        }

        // 5. Spinning Dark-Glass Vinyl Music Screensaver when Idle Morph is active during audio playback
        if (idleMorph > 0.04f && (musicPlaying || mediaActive)) {
            drawSpinningVinylShowcase(c, alpha * idleMorph, activeRgb, brightRgb, softRgb);
        }

        // 6. Sound-Reactive Edge Breathing
        if (audioBreathMix > 0.01f) {
            drawSoundReactiveEdgeBreathing(c, alpha * audioBreathMix, activeRgb, brightRgb);
        }
    }

    /** Floating dark-glass Now Playing pill on the top-left when SmartTube / music plays in background. */
    private void drawNowPlayingPill(Canvas c, float alpha, int activeRgb, int brightRgb, int softRgb) {
        float left = 56f * density;
        float top = 34f * density;
        float pillW = Math.min(248f * density, Math.max(170f * density, cardRect.left - left - 18f * density));
        if (pillW < 110f * density) return;
        float pillH = 44f * density;
        nowPlayingRect.set(left, top, left + pillW, top + pillH);

        fillPaint.setShader(new LinearGradient(
                left, top, left, top + pillH,
                argb((int) (0xCE * alpha), mixRgb(0x140608, activeRgb, 0.16f)),
                argb((int) (0xC0 * alpha), 0x080304),
                Shader.TileMode.CLAMP));
        c.drawRoundRect(nowPlayingRect, pillH * 0.5f, pillH * 0.5f, fillPaint);
        fillPaint.setShader(null);

        strokePaint.setStrokeWidth(1.2f * density);
        strokePaint.setColor(argb((int) (0x7A * alpha), activeRgb));
        c.drawRoundRect(nowPlayingRect, pillH * 0.5f, pillH * 0.5f, strokePaint);

        // Pulsing live dot
        float pulse = 0.65f + 0.35f * (float) Math.sin(elapsedSec * 4.2f);
        float dotX = left + 18f * density;
        float dotY = top + pillH * 0.5f;
        fillPaint.setColor(argb((int) (0x4C * pulse * alpha), activeRgb));
        c.drawCircle(dotX, dotY, 7.5f * density, fillPaint);
        fillPaint.setColor(argb((int) (0xFF * alpha), brightRgb));
        c.drawCircle(dotX, dotY, 3.2f * density, fillPaint);

        float textX = left + 33f * density;
        float availW = pillW - 46f * density;
        String t = mediaTitle.isEmpty() ? "Background Audio" : mediaTitle;
        String a = mediaArtist.isEmpty() ? "NOW PLAYING" : mediaArtist.toUpperCase(Locale.US);

        subPaint.setTextAlign(Paint.Align.LEFT);
        subPaint.setLetterSpacing(0.03f);
        subPaint.setTextSize(11.5f * density);
        subPaint.setColor(argb((int) (0xF5 * alpha), 0xFFFFFF));
        String cutTitle = TextUtils.ellipsize(t, new android.text.TextPaint(subPaint), availW, TextUtils.TruncateAt.END).toString();
        c.drawText(cutTitle, textX, top + 19.5f * density, subPaint);

        subPaint.setLetterSpacing(0.14f);
        subPaint.setTextSize(8.5f * density);
        subPaint.setColor(argb((int) (0xB8 * alpha), softRgb));
        String cutArtist = TextUtils.ellipsize(a, new android.text.TextPaint(subPaint), availW, TextUtils.TruncateAt.END).toString();
        c.drawText(cutArtist, textX, top + 33.5f * density, subPaint);
        subPaint.setLetterSpacing(0.16f);
    }

    /** Spinning Dark-Glass Vinyl Record showcase during Idle Screensaver Morph while music plays. */
    private void drawSpinningVinylShowcase(Canvas c, float mix, int activeRgb, int brightRgb, int softRgb) {
        float cx = cachedW * 0.50f;
        float cy = cachedH * 0.56f;
        float discR = Math.min(cachedH * 0.24f, 132f * density) * (0.86f + 0.14f * mix);

        // Soft ambient crimson glow behind vinyl
        float haloR = Math.max(1f, discR * 1.65f);
        orbPaint.setShader(new RadialGradient(
                cx, cy, haloR,
                new int[]{argb((int) (0x48 * mix), activeRgb), argb((int) (0x16 * mix), activeRgb), 0x00000000},
                new float[]{0f, 0.52f, 1f},
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, haloR, orbPaint);

        c.save();
        c.rotate(vinylAngleDeg, cx, cy);

        // Obsidian smoked-glass vinyl body
        fillPaint.setShader(new RadialGradient(
                cx, cy, Math.max(1f, discR),
                new int[]{argb((int) (0xEC * mix), 0x16090B), argb((int) (0xE8 * mix), 0x080506), argb((int) (0xF2 * mix), 0x120608)},
                new float[]{0f, 0.62f, 1f},
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, discR, fillPaint);
        fillPaint.setShader(null);

        // Micro-grooves catching subtle specular light
        strokePaint.setStrokeWidth(0.9f * density);
        for (int i = 1; i <= 6; i++) {
            float gr = discR * (0.44f + i * 0.082f);
            strokePaint.setColor(argb((int) ((i % 2 == 0 ? 0x26 : 0x14) * mix), brightRgb));
            c.drawCircle(cx, cy, gr, strokePaint);
        }

        // Specular diagonal vinyl sheen
        fillPaint.setShader(new LinearGradient(
                cx - discR, cy - discR, cx + discR, cy + discR,
                new int[]{0x00000000, argb((int) (0x24 * mix), 0xFFFFFF), 0x00000000},
                new float[]{0.35f, 0.50f, 0.65f},
                Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, discR, fillPaint);
        fillPaint.setShader(null);

        // Center album art or glowing crimson label
        float labelR = discR * 0.36f;
        if (mediaArtShader != null && mediaArt != null && !mediaArt.isRecycled()) {
            float scale = (labelR * 2f) / Math.max(1, Math.min(mediaArt.getWidth(), mediaArt.getHeight()));
            artMatrix.reset();
            artMatrix.postTranslate(-mediaArt.getWidth() * 0.5f, -mediaArt.getHeight() * 0.5f);
            artMatrix.postScale(scale, scale);
            artMatrix.postTranslate(cx, cy);
            mediaArtShader.setLocalMatrix(artMatrix);
            artPaint.setShader(mediaArtShader);
            artPaint.setAlpha(Math.round(255 * mix));
            c.drawCircle(cx, cy, labelR, artPaint);
        } else {
            fillPaint.setColor(argb((int) (0xEE * mix), activeRgb));
            c.drawCircle(cx, cy, labelR, fillPaint);
        }

        // Outer luminous rim + center spindle hole
        strokePaint.setStrokeWidth(1.6f * density);
        strokePaint.setColor(argb((int) (0x99 * mix), brightRgb));
        c.drawCircle(cx, cy, discR, strokePaint);
        fillPaint.setColor(argb((int) (0xFF * mix), 0x0A0506));
        c.drawCircle(cx, cy, 7f * density, fillPaint);
        strokePaint.setStrokeWidth(1.2f * density);
        strokePaint.setColor(argb((int) (0xB0 * mix), 0xFFFFFF));
        c.drawCircle(cx, cy, 7f * density, strokePaint);

        c.restore();

        // Editorial Track & Artist beneath the spinning vinyl
        String title = mediaTitle.isEmpty() ? "BACKGROUND AUDIO" : mediaTitle.toUpperCase(Locale.US);
        String artist = mediaArtist.isEmpty() ? "PLAYING ON LUMIO VISION" : mediaArtist.toUpperCase(Locale.US);
        appNamePaint.setTextSize(17f * density);
        appNamePaint.setColor(argb((int) (0xF8 * mix), 0xFFFFFF));
        c.drawText(title, cx, cy + discR + 36f * density, appNamePaint);

        appSubPaint.setTextSize(11f * density);
        appSubPaint.setColor(argb((int) (0xB4 * mix), softRgb));
        c.drawText(artist, cx, cy + discR + 58f * density, appSubPaint);
    }

    private void drawCornerShadowClock(Canvas c, float alpha, LocalTime nowTime) {
        float dayFrac = (nowTime.getHour() + nowTime.getMinute() / 60f) / 24f;
        float angleDeg = dayFrac * 360f - 90f;
        float pivotX = Float.isNaN(fluidSpotX) ? cachedW * 0.5f : fluidSpotX;
        float pivotY = Float.isNaN(focusRowCenterY) ? cachedH * 0.66f : focusRowCenterY;
        float diag = (float) Math.hypot(cachedW, cachedH);

        c.save();
        c.rotate(angleDeg, pivotX, pivotY);
        float halfW = cachedW * 0.42f;
        shadowPaint.setShader(new LinearGradient(
                pivotX - halfW, pivotY, pivotX + halfW, pivotY,
                new int[]{0x00000000, argb((int) (0x2A * alpha), 0x000000), argb((int) (0x18 * alpha), 0x000000), 0x00000000},
                new float[]{0f, 0.35f, 0.68f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(pivotX - halfW, pivotY - 12f * density, pivotX + halfW, pivotY + diag * 0.85f, shadowPaint);
        c.restore();
    }

    private void drawSoundReactiveEdgeBreathing(Canvas c, float mix, int activeRgb, int brightRgb) {
        float subBass = (float) Math.sin(elapsedSec * 4.4f);
        float beat = 0.45f + 0.55f * (subBass * subBass);
        float slowEnv = 0.78f + 0.22f * (float) Math.sin(elapsedSec * 1.35f);
        float pulse = beat * slowEnv * mix;

        float edgePx = 2.6f * density;
        edgeBreathPaint.setStrokeWidth(edgePx);
        edgeBreathPaint.setColor(argb((int) (0x92 * pulse), brightRgb));
        c.drawRect(edgePx * 0.5f, edgePx * 0.5f, cachedW - edgePx * 0.5f, cachedH - edgePx * 0.5f, edgeBreathPaint);

        float bleed = 18f * density;
        int outerC = argb((int) (0x36 * pulse), activeRgb);
        fillPaint.setShader(new LinearGradient(0f, 0f, 0f, bleed, outerC, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, cachedW, bleed, fillPaint);
        fillPaint.setShader(new LinearGradient(0f, cachedH, 0f, cachedH - bleed, outerC, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(0f, cachedH - bleed, cachedW, cachedH, fillPaint);
        fillPaint.setShader(new LinearGradient(0f, 0f, bleed, 0f, outerC, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(0f, 0f, bleed, cachedH, fillPaint);
        fillPaint.setShader(new LinearGradient(cachedW, 0f, cachedW - bleed, 0f, outerC, 0x00000000, Shader.TileMode.CLAMP));
        c.drawRect(cachedW - bleed, 0f, cachedW, cachedH, fillPaint);
        fillPaint.setShader(null);
    }

    private void drawFlowingLiquidLight(Canvas c, float alpha, int activeRgb, int brightRgb, int wineRgb) {
        float t = elapsedSec;
        float orb1X = cachedW * (0.12f + 0.05f * (float) Math.sin(t * 0.21f) + lightBiasX * 0.04f);
        float orb1Y = cachedH * (0.16f + 0.04f * (float) Math.cos(t * 0.18f));
        float orb1R = Math.max(1f, cardW * 0.58f);
        orbPaint.setShader(new RadialGradient(
                orb1X, orb1Y, orb1R,
                new int[]{argb((int) (0x16 * alpha), activeRgb), argb((int) (0x06 * alpha), wineRgb), 0x00000000},
                new float[]{0f, 0.46f, 1f},
                Shader.TileMode.CLAMP));
        c.drawCircle(orb1X, orb1Y, orb1R, orbPaint);

        float orb2X = cachedW * (0.88f + 0.05f * (float) Math.cos(t * 0.17f + 1.1f) + lightBiasX * 0.04f);
        float orb2Y = cachedH * (0.18f + 0.04f * (float) Math.sin(t * 0.19f + 0.6f) - focusUpMix * 0.08f);
        float orb2R = Math.max(1f, cardW * 0.52f);
        orbPaint.setShader(new RadialGradient(
                orb2X, orb2Y, orb2R,
                new int[]{argb((int) (0x14 * alpha), brightRgb), argb((int) (0x06 * alpha), activeRgb), 0x00000000},
                new float[]{0f, 0.44f, 1f},
                Shader.TileMode.CLAMP));
        c.drawCircle(orb2X, orb2Y, orb2R, orbPaint);

        if (!Float.isNaN(fluidSpotX) && idleMorph < 0.98f) {
            float spotA = alpha * (1f - idleMorph);
            float spotY = cachedH * (0.76f - focusUpMix * 0.66f);
            float spotR = Math.max(1f, (175f - focusUpMix * 55f) * density);
            orbPaint.setShader(new RadialGradient(
                    fluidSpotX, spotY, spotR,
                    new int[]{argb((int) (0x24 * spotA), activeRgb), argb((int) (0x0A * spotA), wineRgb), 0x00000000},
                    new float[]{0f, 0.46f, 1f},
                    Shader.TileMode.CLAMP));
            c.drawCircle(fluidSpotX, spotY, spotR, orbPaint);
        }
    }

    private void drawAmbientMotes(Canvas c, float alpha, int activeRgb, int brightRgb) {
        if (!motesInit) return;
        if (weatherPrecip == WeatherHelper.PRECIP_RAIN) {
            strokePaint.setStrokeWidth(1.1f * density);
            for (int i = 0; i < MOTE_COUNT; i++) {
                int a = (int) (130 * malpha[i] * alpha);
                strokePaint.setColor(argb(a, (i % 3 == 0) ? brightRgb : 0xDDEEFF));
                float len = (10f + msize[i] * 4f) * density;
                c.drawLine(mx[i], my[i], mx[i] - len * 0.16f, my[i] + len, strokePaint);
            }
            return;
        }
        int count = (weatherPrecip == WeatherHelper.PRECIP_SNOW || weatherPrecip == WeatherHelper.PRECIP_MIST) ? MOTE_COUNT : 8;
        for (int i = 0; i < count; i++) {
            float twinkle = 0.55f + 0.45f * (float) Math.sin(elapsedSec * 1.6f + mphase[i]);
            int a = (int) (255 * malpha[i] * twinkle * alpha);
            int col = weatherPrecip == WeatherHelper.PRECIP_SNOW ? 0xF0F4FF : ((i % 3 == 0) ? brightRgb : activeRgb);
            fillPaint.setColor(argb(a, col));
            c.drawCircle(mx[i], my[i], msize[i], fillPaint);
        }
    }

    private void drawLiquidGlassWidget(Canvas c, float alpha, LocalTime now, int activeRgb, int brightRgb, int softRgb) {
        float glintX = cardRect.centerX() + (lightBiasX * 0.42f + 0.14f * (float) Math.sin(elapsedSec * 0.45f)) * cardW;

        c.drawRoundRect(cardRect, cardR, cardR, cardFillPaint);

        cardSpecPaint.setShader(new RadialGradient(
                glintX, cardRect.top - 12f * density, Math.max(1f, cardW * 0.56f),
                new int[]{argb((int) (0x28 * alpha), brightRgb), argb((int) (0x12 * alpha), 0xFFFFFF), 0x00000000},
                new float[]{0f, 0.36f, 1f},
                Shader.TileMode.CLAMP));
        c.save();
        c.clipRect(cardRect.left, cardRect.top, cardRect.right, cardRect.top + cardH * 0.52f);
        c.drawRoundRect(cardRect, cardR, cardR, cardSpecPaint);
        c.restore();

        float x0 = cardRect.left + (lightBiasX + 1f) * 0.25f * cardW;
        float x1 = cardRect.right - (1f - lightBiasX) * 0.25f * cardW;
        cardStrokePaint.setShader(new LinearGradient(
                x0, cardRect.top, x1, cardRect.bottom,
                new int[]{argb((int) (0x6E * alpha), brightRgb), argb((int) (0x2A * alpha), 0xFFFFFF), argb((int) (0x54 * alpha), activeRgb)},
                new float[]{0f, 0.48f, 1f},
                Shader.TileMode.CLAMP));
        cardStrokePaint.setStrokeWidth(1.35f * density);
        c.drawRoundRect(cardRect, cardR, cardR, cardStrokePaint);

        // Glass Sleep Timer glowing countdown progress bar along the top rim of the Clock card
        long nowUp = SystemClock.uptimeMillis();
        boolean timerActive = sleepEndUptimeMs > nowUp && sleepTotalMs > 0L;
        if (timerActive) {
            float remFrac = clamp((sleepEndUptimeMs - nowUp) / (float) sleepTotalMs, 0f, 1f);
            float barLeft = cardRect.left + cardR;
            float barRight = cardRect.right - cardR;
            float barEnd = barLeft + (barRight - barLeft) * remFrac;
            fillPaint.setShader(new LinearGradient(
                    barLeft, cardRect.top, Math.max(barLeft + 1f, barEnd), cardRect.top,
                    new int[]{argb((int) (0x80 * alpha), activeRgb), argb((int) (0xFF * alpha), brightRgb)},
                    null, Shader.TileMode.CLAMP));
            c.drawRoundRect(barLeft, cardRect.top - 1.2f * density, barEnd, cardRect.top + 2.2f * density,
                    2f * density, 2f * density, fillPaint);
            fillPaint.setShader(null);
        }

        LocalDate today = LocalDate.now();
        boolean is24 = "24".equals(clockFormat) || (!"12".equals(clockFormat) && DateFormat.is24HourFormat(getContext()));
        int hour24 = now.getHour();
        int hour = is24 ? hour24 : (hour24 % 12 == 0 ? 12 : hour24 % 12);
        String hh = is24 ? String.format(Locale.US, "%02d", hour) : String.valueOf(hour);
        String mm = String.format(Locale.US, "%02d", now.getMinute());
        String ampm = is24 ? "" : (hour24 < 12 ? "AM" : "PM");
        float secFraction = (now.getSecond() + now.getNano() / 1_000_000_000f) / 60f;

        float splitX = cardRect.left + cardW * 0.585f;
        strokePaint.setStrokeWidth(density);
        strokePaint.setShader(new LinearGradient(
                splitX, cardRect.top + 22f * density, splitX, cardRect.bottom - 22f * density,
                new int[]{0x00000000, argb((int) (0x4A * alpha), activeRgb), argb((int) (0x36 * alpha), 0xFFFFFF), 0x00000000},
                new float[]{0f, 0.35f, 0.65f, 1f},
                Shader.TileMode.CLAMP));
        c.drawLine(splitX, cardRect.top + 22f * density, splitX, cardRect.bottom - 22f * density, strokePaint);
        strokePaint.setShader(null);

        float clockLeft = cardRect.left + (multiRow ? 22f : 28f) * density;
        float clockRight = splitX - (multiRow ? 18f : 24f) * density;

        String phase = hour24 < 5 ? "LATE NIGHT" : hour24 < 12 ? "MORNING" : hour24 < 17 ? "AFTERNOON" : hour24 < 21 ? "EVENING" : "NIGHT";
        if (timerActive) {
            long remMin = Math.max(1L, (sleepEndUptimeMs - nowUp + 59_999L) / 60_000L);
            phase = phase + "  ·  SLEEP " + remMin + "M";
        } else if (!weatherBadge.isEmpty()) {
            phase = phase + "  ·  " + weatherBadge;
        }
        subPaint.setTextAlign(Paint.Align.LEFT);
        subPaint.setTextSize((multiRow ? 9f : 10f) * density);
        subPaint.setColor(argb((int) (0xB8 * alpha), timerActive ? brightRgb : softRgb));
        c.drawText(phase, clockLeft, cardRect.top + (multiRow ? 28f : 36f) * density, subPaint);

        float clockCenterX = (cardRect.left + splitX) * 0.5f - (ampm.isEmpty() ? 0f : (multiRow ? 10f : 12f) * density);
        float clockBaseline = cardRect.centerY() + (multiRow ? 21f : 26f) * density;

        timePaint.setTextSize((multiRow ? 56f : 74f) * density);
        timePaint.setColor(argb((int) (0xFF * alpha), 0xFFFFFF));

        float colonBreath = 0.62f + 0.38f * (float) Math.sin(elapsedSec * Math.PI);
        colonPaint.setTextSize((multiRow ? 51f : 68f) * density);
        colonPaint.setColor(argb((int) (0xFF * colonBreath * alpha), activeRgb));

        float colonX = clockCenterX - (multiRow ? 5f : 6f) * density;
        float colonGap = (multiRow ? 8f : 10f) * density;
        timePaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(hh, colonX - colonGap, clockBaseline, timePaint);
        c.drawText(":", colonX, clockBaseline - (multiRow ? 4f : 5f) * density, colonPaint);
        timePaint.setTextAlign(Paint.Align.LEFT);
        c.drawText(mm, colonX + colonGap, clockBaseline, timePaint);

        if (!ampm.isEmpty()) {
            float mmWidth = timePaint.measureText(mm);
            float pillLeft = colonX + (multiRow ? 12f : 16f) * density + mmWidth;
            float pillTop = cardRect.centerY() - (multiRow ? 18f : 24f) * density;
            float pw = (multiRow ? 32f : 36f) * density;
            float ph = (multiRow ? 18f : 20f) * density;
            pillRect.set(pillLeft, pillTop, pillLeft + pw, pillTop + ph);
            fillPaint.setColor(argb((int) (0x34 * alpha), activeRgb));
            c.drawRoundRect(pillRect, ph * 0.5f, ph * 0.5f, fillPaint);
            strokePaint.setStrokeWidth(density);
            strokePaint.setColor(argb((int) (0x76 * alpha), activeRgb));
            c.drawRoundRect(pillRect, ph * 0.5f, ph * 0.5f, strokePaint);

            badgePaint.setTextSize((multiRow ? 9.5f : 10.5f) * density);
            badgePaint.setColor(argb((int) (0xFF * alpha), brightRgb));
            c.drawText(ampm, pillRect.centerX(), pillRect.centerY() + 3.4f * density, badgePaint);
        }

        float ribY = cardRect.bottom - (multiRow ? 19f : 26f) * density;
        float ribW = clockRight - clockLeft;
        fillPaint.setColor(argb((int) (0x1C * alpha), 0xFFFFFF));
        c.drawRoundRect(clockLeft, ribY, clockRight, ribY + 2.4f * density, 2f * density, 2f * density, fillPaint);

        float fillEnd = clockLeft + Math.max(8f * density, ribW * secFraction);
        fillPaint.setShader(new LinearGradient(
                clockLeft, ribY, fillEnd, ribY,
                new int[]{argb((int) (0x24 * alpha), activeRgb), argb((int) (0xE8 * alpha), activeRgb), argb((int) (0xFF * alpha), brightRgb)},
                new float[]{0f, 0.72f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRoundRect(clockLeft, ribY, fillEnd, ribY + 2.4f * density, 2f * density, 2f * density, fillPaint);
        fillPaint.setShader(null);
        fillPaint.setColor(argb((int) (0x55 * alpha), activeRgb));
        c.drawCircle(fillEnd, ribY + 1.2f * density, 5.0f * density, fillPaint);
        fillPaint.setColor(argb((int) (0xFF * alpha), 0xFFFFFF));
        c.drawCircle(fillEnd, ribY + 1.2f * density, 1.9f * density, fillPaint);

        float calLeft = splitX + (multiRow ? 22f : 26f) * density;
        float calRight = cardRect.right - (multiRow ? 22f : 26f) * density;

        String monthYear = today.format(MONTH_YEAR_FMT).toUpperCase(Locale.US);
        subPaint.setTextAlign(Paint.Align.LEFT);
        subPaint.setTextSize((multiRow ? 10f : 11f) * density);
        subPaint.setColor(argb((int) (0xF2 * alpha), activeRgb));
        c.drawText(monthYear, calLeft, cardRect.top + (multiRow ? 29f : 38f) * density, subPaint);

        float dotBreath = 0.72f + 0.28f * (float) Math.sin(elapsedSec * 2.1f);
        int statusRgb = !netOnline ? 0x808080 : (vpnActive ? 0x00E676 : activeRgb);
        String statusWord = !netOnline ? "OFFLINE" : (vpnActive ? "VPN" : "LIVE");
        subPaint.setTextAlign(Paint.Align.RIGHT);
        subPaint.setTextSize((multiRow ? 8.8f : 9.5f) * density);
        subPaint.setColor(argb((int) (0xB0 * alpha), vpnActive ? 0x7CFFAC : softRgb));
        c.drawText(statusWord, calRight, cardRect.top + (multiRow ? 28.5f : 37.5f) * density, subPaint);
        float dotX = calRight - subPaint.measureText(statusWord) - 8f * density;
        float dotY = cardRect.top + (multiRow ? 25.4f : 34.2f) * density;
        fillPaint.setColor(argb((int) (0x45 * dotBreath * alpha), statusRgb));
        c.drawCircle(dotX, dotY, 5.0f * density, fillPaint);
        fillPaint.setColor(argb((int) (0xFF * alpha), statusRgb));
        c.drawCircle(dotX, dotY, 2.4f * density, fillPaint);

        String dayNum = String.valueOf(today.getDayOfMonth());
        dayNumPaint.setTextSize((multiRow ? 33f : 42f) * density);
        dayNumPaint.setColor(argb((int) (0xFF * alpha), 0xFFFFFF));
        float numY = cardRect.top + (multiRow ? 68f : 89f) * density;
        c.drawText(dayNum, calLeft - 2f * density, numY, dayNumPaint);

        float numW = dayNumPaint.measureText(dayNum);
        String weekday = today.format(WEEKDAY_FMT).toUpperCase(Locale.US);
        subPaint.setTextAlign(Paint.Align.LEFT);
        subPaint.setTextSize((multiRow ? 10.8f : 12.5f) * density);
        subPaint.setColor(argb((int) (0xDC * alpha), softRgb));
        c.drawText(weekday, calLeft + numW + 9f * density, numY - (multiRow ? 6f : 8f) * density, subPaint);

        int todayIdx = today.getDayOfWeek().getValue() - 1;
        float stripY = cardRect.bottom - (multiRow ? 21f : 30f) * density;
        float step = (calRight - calLeft) / 6f;
        float haloBreath = 0.85f + 0.15f * (float) Math.sin(elapsedSec * 2.0f);

        for (int i = 0; i < 7; i++) {
            float dx = calLeft + i * step;
            boolean isToday = (i == todayIdx);
            if (isToday) {
                fillPaint.setColor(argb((int) (0x44 * haloBreath * alpha), activeRgb));
                c.drawCircle(dx, stripY - 3.5f * density, ((multiRow ? 9.5f : 11.5f) * haloBreath) * density, fillPaint);
                fillPaint.setColor(argb((int) (0xFF * alpha), activeRgb));
                c.drawCircle(dx, stripY - 3.5f * density, (multiRow ? 6.6f : 7.6f) * density, fillPaint);
                badgePaint.setTextSize((multiRow ? 8.2f : 9f) * density);
                badgePaint.setColor(argb((int) (0xFF * alpha), 0xFFFFFF));
                c.drawText(WEEK_LETTERS[i], dx, stripY - 0.6f * density, badgePaint);
            } else {
                badgePaint.setTextSize((multiRow ? 8.2f : 9f) * density);
                badgePaint.setColor(argb((int) (0x72 * alpha), 0xFFFFFF));
                c.drawText(WEEK_LETTERS[i], dx, stripY - 0.6f * density, badgePaint);
            }
        }
    }

    private void drawFocusedAppCaption(Canvas c, float alpha, int activeRgb, int brightRgb, int softRgb) {
        float cx = cachedW * 0.50f;
        float cy = captionY + labelDriftY;
        float a = alpha * labelFade;

        appNamePaint.setTextSize((multiRow ? 13f : 14f) * density);
        appNamePaint.setColor(argb((int) (0xF5 * a), 0xFFFFFF));
        c.drawText(targetLabel, cx, cy, appNamePaint);

        float bw = Math.max(24f * density, barWidthPx);
        fillPaint.setShader(new LinearGradient(
                cx - bw * 0.5f, cy, cx + bw * 0.5f, cy,
                new int[]{argb((int) (0x55 * alpha), activeRgb), argb((int) (0xFF * alpha), brightRgb), argb((int) (0x55 * alpha), activeRgb)},
                new float[]{0f, 0.5f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRoundRect(cx - bw * 0.5f, cy + 7f * density, cx + bw * 0.5f, cy + 9.4f * density,
                2f * density, 2f * density, fillPaint);
        fillPaint.setShader(null);

        if (!targetSub.isEmpty()) {
            appSubPaint.setTextSize((multiRow ? 9.2f : 10f) * density);
            appSubPaint.setColor(argb((int) (0x92 * a), softRgb));
            c.drawText(targetSub, cx, cy + (multiRow ? 22f : 25f) * density, appSubPaint);
        }
    }

    private static int mixRgb(int base, int tint, float amount) {
        int r1 = (base >> 16) & 0xFF, g1 = (base >> 8) & 0xFF, b1 = base & 0xFF;
        int r2 = (tint >> 16) & 0xFF, g2 = (tint >> 8) & 0xFF, b2 = tint & 0xFF;
        int r = Math.round(r1 + (r2 - r1) * amount);
        int g = Math.round(g1 + (g2 - g1) * amount);
        int b = Math.round(b1 + (b2 - b1) * amount);
        return (r << 16) | (g << 8) | b;
    }

    private static int argb(int alpha, int rgb) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (rgb & 0xFFFFFF);
    }

    private static float clamp(float v, float min, float max) {
        return Math.max(min, Math.min(max, v));
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stop();
    }
}
