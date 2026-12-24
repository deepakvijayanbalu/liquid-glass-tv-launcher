package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * Translucent Liquid Glass focus highlight with:
 * - Magnetic Focus Ribbon (stretched translucent pill between leading & trailing springs).
 * - Velocity-Reactive "Molten Glass" heat glow + fading optical light trail across recently crossed tiles.
 * - Directional Spotlight Sweep from the exact pressed D-pad edge.
 */
public class GlassView extends View {

    private static final long SWEEP_DURATION_MS = 340L;
    private static final long TRAIL_LIFETIME_MS = 380L;
    private static final int TRAIL_SLOTS = 4;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint specular = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trailPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trailRimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final RectF ribbonRect = new RectF();
    private final Path clipPath = new Path();
    private final float density;
    private float radius;
    private int glowRgb = 0xFFFFFF;
    private int glowAlpha = 0x30;
    private boolean flat;
    private boolean halo;
    private boolean hud;
    private boolean ribbonMode;
    private int baseHudRgb = 0xE50914;
    private float curR = 229f, curG = 9f, curB = 20f;
    private float tgtR = 229f, tgtG = 9f, tgtB = 20f;

    // Velocity-Reactive Molten Glass heat (0 = calm, 1 = incandescent zip) + optical wake ring buffer
    private float moltenHeat;
    private final RectF[] trailRects = new RectF[TRAIL_SLOTS];
    private final long[] trailTimes = new long[TRAIL_SLOTS];
    private int trailCursor;

    // Directional Spotlight Sweep state
    private long sweepStartMs = -1L;
    private int sweepDirX = 1;
    private int sweepDirY = 0;

    private boolean hudAnimating;
    private final Runnable hudTick = new Runnable() {
        @Override
        public void run() {
            if (!hud || !hudAnimating) return;
            curR += (tgtR - curR) * 0.14f;
            curG += (tgtG - curG) * 0.14f;
            curB += (tgtB - curB) * 0.14f;
            if (moltenHeat > 0.005f) moltenHeat *= 0.91f;
            else moltenHeat = 0f;
            invalidate();
            postOnAnimation(this);
        }
    };

    public GlassView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        radius = 20f * density;
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(1.5f * density);
        rim.setColor(0xCCFFFFFF);
        glow.setStyle(Paint.Style.STROKE);
        sweepPaint.setStyle(Paint.Style.FILL);
        trailPaint.setStyle(Paint.Style.FILL);
        trailRimPaint.setStyle(Paint.Style.STROKE);
        trailRimPaint.setStrokeWidth(1.2f * density);
        for (int i = 0; i < TRAIL_SLOTS; i++) trailRects[i] = new RectF();
        setLayerType(LAYER_TYPE_HARDWARE, null);
    }

    void setAccent(int argb) {
        if (argb == 0) {
            glowRgb = 0xFFFFFF;
            glowAlpha = 0x30;
            rim.setColor(0xCCFFFFFF);
        } else {
            glowRgb = argb & 0xFFFFFF;
            glowAlpha = 0x70;
            int r = (((glowRgb >> 16) & 0xFF) + 255 * 2) / 3, g = (((glowRgb >> 8) & 0xFF) + 255 * 2) / 3,
                    b = ((glowRgb & 0xFF) + 255 * 2) / 3;
            rim.setColor(0xE6000000 | (r << 16) | (g << 8) | b);
        }
        invalidate();
    }

    void setHudAccent(int argb) {
        baseHudRgb = argb & 0xFFFFFF;
        curR = tgtR = (baseHudRgb >> 16) & 0xFF;
        curG = tgtG = (baseHudRgb >> 8) & 0xFF;
        curB = tgtB = baseHudRgb & 0xFF;
        invalidate();
    }

    /** Smoothly shifts base + target focus accent when switching wallpapers dynamically. */
    void setHudAccentSmooth(int argb) {
        baseHudRgb = argb & 0xFFFFFF;
        tgtR = (baseHudRgb >> 16) & 0xFF;
        tgtG = (baseHudRgb >> 8) & 0xFF;
        tgtB = baseHudRgb & 0xFF;
    }

    /** Smoothly shifts focus rim/glow toward the focused app's blended palette. */
    void setDynamicAccent(int argb) {
        int rgb = argb == 0 ? baseHudRgb : (argb & 0xFFFFFF);
        tgtR = (rgb >> 16) & 0xFF;
        tgtG = (rgb >> 8) & 0xFF;
        tgtB = rgb & 0xFF;
    }

    /** Enables full-screen zero-relayout Magnetic Focus Ribbon mode. */
    void setRibbonMode(boolean enabled) {
        ribbonMode = enabled;
        if (!enabled) ribbonRect.setEmpty();
        invalidate();
    }

    /** Updates the live stretched pill bounds in root coordinates (leading + trailing spring union). */
    void setRibbonRect(float left, float top, float right, float bottom) {
        ribbonRect.set(left, top, right, bottom);
        invalidate();
    }

    /**
     * Feeds velocity heat and records the previous tile rect into the optical light trail buffer
     * whenever the user zips rapidly across tiles.
     */
    void addMoltenWake(float prevLeft, float prevTop, float prevRight, float prevBottom, float speedBoost) {
        if (!hud || !ribbonMode) return;
        moltenHeat = Math.min(1f, moltenHeat + speedBoost);
        if (prevRight - prevLeft > 10f && prevBottom - prevTop > 10f) {
            trailRects[trailCursor].set(prevLeft, prevTop, prevRight, prevBottom);
            trailTimes[trailCursor] = SystemClock.uptimeMillis();
            trailCursor = (trailCursor + 1) % TRAIL_SLOTS;
        }
    }

    /** Sweeps a soft optical spotlight beam across the tile from the exact D-pad entry edge. */
    void triggerSpotlightSweep(int dirX, int dirY) {
        if (dirX == 0 && dirY == 0) {
            sweepDirX = 1;
            sweepDirY = 0;
        } else {
            sweepDirX = dirX;
            sweepDirY = dirY;
        }
        sweepStartMs = SystemClock.uptimeMillis();
        invalidate();
    }

    void triggerLockOn() {}

    void startHudAnimation() {
        if (!hud || hudAnimating) return;
        hudAnimating = true;
        removeCallbacks(hudTick);
        postOnAnimation(hudTick);
    }

    void stopHudAnimation() {
        hudAnimating = false;
        removeCallbacks(hudTick);
    }

    void setStyle(String style) {
        hud = Config.GLASS_HUD.equals(style);
        flat = Config.GLASS_RIM.equals(style) || Config.GLASS_HALO.equals(style);
        halo = Config.GLASS_HALO.equals(style);
        rim.setStrokeWidth((hud ? 1.85f : flat ? 2f : 1.5f) * density);
        setLayerType(hud ? LAYER_TYPE_NONE : LAYER_TYPE_HARDWARE, null);
        if (!hud) stopHudAnimation();
        if (getWidth() > 0 && getHeight() > 0) updateShaders(getWidth(), getHeight());
        invalidate();
    }

    void setRadius(float px) {
        radius = px;
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        updateShaders(w, h);
    }

    private void updateShaders(int w, int h) {
        fill.setShader(new LinearGradient(0, 0, 0, Math.max(1, h), 0x3DFFFFFF, 0x12FFFFFF, Shader.TileMode.CLAMP));
        specular.setShader(new LinearGradient(0, 0, 0, Math.max(1f, h * 0.45f), 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        if (!hud) rim.setShader(null);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float inset = 6f * density;
        if (hud && ribbonMode) {
            if (ribbonRect.width() <= inset * 2f + 1f || ribbonRect.height() <= inset * 2f + 1f) return;
            rect.set(ribbonRect.left + inset, ribbonRect.top + inset,
                    ribbonRect.right - inset, ribbonRect.bottom - inset);
        } else {
            rect.set(inset, inset, getWidth() - inset, getHeight() - inset);
        }
        if (rect.width() <= 1f || rect.height() <= 1f) return;

        if (hud) {
            int r = Math.max(0, Math.min(255, Math.round(curR)));
            int g = Math.max(0, Math.min(255, Math.round(curG)));
            int b = Math.max(0, Math.min(255, Math.round(curB)));
            int dynRgb = (r << 16) | (g << 8) | b;
            // Molten heat pushes the rim & glow hotter toward incandescent white-crimson as velocity climbs
            float hot = moltenHeat;
            int brightMix = Math.round(6 + hot * 3.5f);
            int brightRgb = (Math.min(255, r + (255 - r) * brightMix / 10) << 16)
                    | (Math.min(255, g + (255 - g) * brightMix / 10) << 8)
                    | Math.min(255, b + (255 - b) * brightMix / 10);

            long nowMs = SystemClock.uptimeMillis();
            float t = nowMs * 0.001f;
            float breath = 0.86f + 0.14f * (float) Math.sin(t * 1.9f);
            float glintFrac = 0.5f + 0.40f * (float) Math.sin(t * 0.85f);
            float glintX = rect.left + rect.width() * glintFrac;

            // 0. Velocity-Reactive Optical Light Trail across recently crossed tiles
            if (ribbonMode) {
                for (int i = 0; i < TRAIL_SLOTS; i++) {
                    long age = nowMs - trailTimes[i];
                    if (trailTimes[i] <= 0L || age < 0L || age >= TRAIL_LIFETIME_MS) continue;
                    RectF tr = trailRects[i];
                    if (tr.width() <= inset * 2f + 2f || tr.height() <= inset * 2f + 2f) continue;
                    float fade = 1f - age / (float) TRAIL_LIFETIME_MS;
                    fade = fade * fade;
                    float tl = tr.left + inset, tt = tr.top + inset, tRight = tr.right - inset, tb = tr.bottom - inset;
                    trailPaint.setColor((Math.round(0x28 * fade * (0.5f + hot * 0.6f)) << 24) | dynRgb);
                    canvas.drawRoundRect(tl, tt, tRight, tb, radius, radius, trailPaint);
                    trailRimPaint.setColor((Math.round(0x64 * fade) << 24) | brightRgb);
                    canvas.drawRoundRect(tl, tt, tRight, tb, radius, radius, trailRimPaint);
                }
            }

            // 1. Soft luminous halo rings (intensify smoothly when moving fast = molten glass)
            int rings = 9;
            float haloSpread = inset * (1f + hot * 0.45f);
            float step = haloSpread / rings;
            glow.setStrokeWidth(step + 0.55f);
            float glowBoost = 1f + hot * 0.48f;
            for (int i = 0; i < rings; i++) {
                float o = step * (i + 0.5f);
                float f = 1f - (float) i / rings;
                int a = Math.min(255, Math.round(0x5A * f * f * breath * glowBoost));
                glow.setColor((a << 24) | (hot > 0.45f && i < 2 ? brightRgb : dynRgb));
                canvas.drawRoundRect(rect.left - o, rect.top - o, rect.right + o, rect.bottom + o,
                        radius + o, radius + o, glow);
            }

            // 2. Translucent stretched liquid-pill interior sheen
            fill.setShader(new LinearGradient(
                    rect.left, rect.top, rect.left, rect.bottom,
                    (Math.min(255, Math.round(0x1E + hot * 0x1A)) << 24) | brightRgb,
                    (0x0A << 24) | dynRgb,
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rect, radius, radius, fill);

            // 3. Top specular glass highlight
            specular.setShader(new RadialGradient(
                    glintX, rect.top, Math.max(1f, rect.width() * 0.65f),
                    new int[]{(0x38 << 24) | brightRgb, 0x16FFFFFF, 0x00000000},
                    new float[]{0f, 0.42f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.save();
            canvas.clipRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.44f);
            canvas.drawRoundRect(rect, radius, radius, specular);
            canvas.restore();

            // 4. Directional Spotlight Sweep across the focused tile from the exact pressed arrow edge
            if (sweepStartMs >= 0L) {
                long elapsed = nowMs - sweepStartMs;
                if (elapsed >= 0L && elapsed < SWEEP_DURATION_MS) {
                    float raw = elapsed / (float) SWEEP_DURATION_MS;
                    float p = 1f - (1f - raw) * (1f - raw);
                    float fade = (float) Math.sin(raw * Math.PI);
                    drawSpotlightSweep(canvas, p, fade, dynRgb, brightRgb);
                } else if (elapsed >= SWEEP_DURATION_MS) {
                    sweepStartMs = -1L;
                }
            }

            // 5. Crisp optical liquid-glass perimeter rim (thickens subtly when molten)
            rim.setStrokeWidth((1.85f + hot * 0.65f) * density);
            rim.setShader(new LinearGradient(
                    glintX - rect.width() * 0.55f, rect.top,
                    glintX + rect.width() * 0.55f, rect.bottom,
                    new int[]{(0xFA << 24) | brightRgb, (0xF0 << 24) | dynRgb, (0xB8 << 24) | dynRgb},
                    new float[]{0f, 0.52f, 1f},
                    Shader.TileMode.CLAMP));
            canvas.drawRoundRect(rect, radius, radius, rim);
            return;
        }

        if (!flat || halo) {
            int rings = 12;
            float step = inset / rings;
            int alpha = flat ? glowAlpha / 2 : glowAlpha;
            glow.setStrokeWidth(step + 0.5f);
            for (int i = 0; i < rings; i++) {
                float o = step * (i + 0.5f);
                float t = 1f - (float) i / rings;
                glow.setColor(Math.round(alpha * t) << 24 | glowRgb);
                canvas.drawRoundRect(rect.left - o, rect.top - o, rect.right + o, rect.bottom + o, radius + o, radius + o, glow);
            }
        }
        if (flat) {
            canvas.drawRoundRect(rect, radius, radius, rim);
            return;
        }

        canvas.drawRoundRect(rect, radius, radius, fill);
        canvas.save();
        canvas.clipRect(rect.left, rect.top, rect.right, rect.top + rect.height() * 0.45f);
        canvas.drawRoundRect(rect, radius, radius, specular);
        canvas.restore();
        canvas.drawRoundRect(rect, radius, radius, rim);
    }

    private void drawSpotlightSweep(Canvas canvas, float p, float fade, int dynRgb, int brightRgb) {
        int coreA = Math.round(0x88 * fade);
        int edgeA = Math.round(0x36 * fade);
        if (coreA <= 2) return;

        float x0, y0, x1, y1;
        if (Math.abs(sweepDirX) >= Math.abs(sweepDirY)) {
            float span = rect.width() * 0.44f;
            float travel = rect.width() + span * 1.4f;
            float cx = sweepDirX >= 0
                    ? (rect.left - span * 0.7f + travel * p)
                    : (rect.right + span * 0.7f - travel * p);
            float slant = rect.height() * 0.22f;
            x0 = cx - span * 0.5f;
            y0 = rect.top;
            x1 = cx + span * 0.5f + slant;
            y1 = rect.bottom;
        } else {
            float span = rect.height() * 0.52f;
            float travel = rect.height() + span * 1.4f;
            float cy = sweepDirY >= 0
                    ? (rect.top - span * 0.7f + travel * p)
                    : (rect.bottom + span * 0.7f - travel * p);
            x0 = rect.left;
            y0 = cy - span * 0.5f;
            x1 = rect.left + rect.width() * 0.16f;
            y1 = cy + span * 0.5f;
        }

        sweepPaint.setShader(new LinearGradient(
                x0, y0, x1, y1,
                new int[]{0x00000000, (edgeA << 24) | dynRgb, (coreA << 24) | brightRgb, (edgeA << 24) | dynRgb, 0x00000000},
                new float[]{0f, 0.28f, 0.5f, 0.72f, 1f},
                Shader.TileMode.CLAMP));

        clipPath.reset();
        clipPath.addRoundRect(rect, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clipPath);
        canvas.drawRect(rect, sweepPaint);
        canvas.restore();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopHudAnimation();
    }
}
