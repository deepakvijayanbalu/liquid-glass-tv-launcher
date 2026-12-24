package com.gathin.tvhome;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * Aperture Launch Iris + Refractive Shockwave Ripple:
 * - Expands a rounded optical mask straight out of a clicked tile's exact corners to fill the display.
 * - Simultaneously fires a single glass-refractive shockwave ring rippling outward from the tile center.
 */
public class ApertureOverlayView extends View {

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bloomPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shockPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shockOuterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF startRect = new RectF();
    private final RectF curRect = new RectF();
    private final float density;

    private float startRadius;
    private float progress;
    private int brandRgb = 0xE50914;
    private int deepRgb = 0x160204;
    private ValueAnimator animator;

    public ApertureOverlayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        fillPaint.setStyle(Paint.Style.FILL);
        bloomPaint.setStyle(Paint.Style.FILL);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(2.4f * density);
        shockPaint.setStyle(Paint.Style.STROKE);
        shockOuterPaint.setStyle(Paint.Style.STROKE);
    }

    /** Expands from the tile's exact root-coordinate rect to full screen with a refractive shockwave ripple. */
    public void launchFrom(RectF tileRect, float cornerRadiusPx, int brandColor, Runnable onReady) {
        if (animator != null) animator.cancel();
        startRect.set(tileRect);
        startRadius = cornerRadiusPx;
        brandRgb = brandColor & 0xFFFFFF;
        deepRgb = mixRgb(0x050304, brandRgb, 0.24f);
        progress = 0f;
        setAlpha(1f);
        setVisibility(VISIBLE);

        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(240L);
        animator.setInterpolator(new DecelerateInterpolator(2.2f));
        animator.addUpdateListener(a -> {
            progress = (float) a.getAnimatedValue();
            invalidate();
        });
        animator.addListener(new AnimatorListenerAdapter() {
            private boolean launched;

            @Override
            public void onAnimationEnd(Animator animation) {
                if (!launched) {
                    launched = true;
                    if (onReady != null) onReady.run();
                }
            }
        });
        animator.start();
    }

    /** Smoothly dissolves the iris when returning Home. */
    public void dismissSmooth() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
        if (getVisibility() != VISIBLE) return;
        animate().cancel();
        animate().alpha(0f).setDuration(180L).withEndAction(() -> {
            setVisibility(GONE);
            setAlpha(1f);
            progress = 0f;
        }).start();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        float t = progress;
        float l = startRect.left * (1f - t);
        float top = startRect.top * (1f - t);
        float r = startRect.right + (w - startRect.right) * t;
        float b = startRect.bottom + (h - startRect.bottom) * t;
        float rad = startRadius * (1f - t);
        curRect.set(l, top, r, b);

        // 1. Brand-tinted obsidian aperture core
        int coreAlpha = Math.round(0xEA * Math.min(1f, 0.45f + t * 0.65f));
        fillPaint.setColor((coreAlpha << 24) | deepRgb);
        canvas.drawRoundRect(curRect, rad, rad, fillPaint);

        // 2. Luminous brand color bloom expanding out from the tile's center
        float cx = curRect.centerX();
        float cy = curRect.centerY();
        float bloomR = Math.max(1f, Math.max(curRect.width(), curRect.height()) * 0.68f);
        int bloomAlpha = Math.round(0x88 * (1f - t * 0.25f));
        bloomPaint.setShader(new RadialGradient(
                cx, cy, bloomR,
                new int[]{(bloomAlpha << 24) | brandRgb, ((bloomAlpha / 3) << 24) | brandRgb, 0x00000000},
                new float[]{0f, 0.48f, 1f},
                Shader.TileMode.CLAMP));
        canvas.save();
        canvas.clipRect(curRect);
        canvas.drawRoundRect(curRect, rad, rad, bloomPaint);
        canvas.restore();

        // 3. Refractive Glass Shockwave Ripple expanding outward from the clicked tile center
        float shockCx = startRect.centerX();
        float shockCy = startRect.centerY();
        float shockStartR = Math.max(20f * density, startRect.width() * 0.42f);
        float shockR = shockStartR + (460f * density) * t;
        float shockFade = (1f - t) * (1f - t * 0.35f);
        if (shockFade > 0.02f) {
            int brightRgb = mixRgb(brandRgb, 0xFFFFFF, 0.62f);
            shockOuterPaint.setStrokeWidth((14f * (1f - t * 0.55f)) * density);
            shockOuterPaint.setColor((Math.round(0x46 * shockFade) << 24) | brandRgb);
            canvas.drawCircle(shockCx, shockCy, shockR, shockOuterPaint);

            shockPaint.setStrokeWidth((2.4f * (1f - t * 0.4f)) * density);
            shockPaint.setColor((Math.round(0xDD * shockFade) << 24) | brightRgb);
            canvas.drawCircle(shockCx, shockCy, shockR + 1.5f * density, shockPaint);
        }

        // 4. Sharp glowing brand iris rim fading cleanly as it kisses the screen perimeter
        int rimAlpha = Math.round(0xF0 * (1f - t * 0.72f));
        if (rimAlpha > 4) {
            rimPaint.setColor((rimAlpha << 24) | mixRgb(brandRgb, 0xFFFFFF, 0.45f));
            canvas.drawRoundRect(curRect, rad, rad, rimPaint);
        }
    }

    private static int mixRgb(int a, int b, float t) {
        int r = Math.round(((a >> 16) & 0xFF) + (((b >> 16) & 0xFF) - ((a >> 16) & 0xFF)) * t);
        int g = Math.round(((a >> 8) & 0xFF) + (((b >> 8) & 0xFF) - ((a >> 8) & 0xFF)) * t);
        int bl = Math.round((a & 0xFF) + ((b & 0xFF) - (a & 0xFF)) * t);
        return (Math.max(0, Math.min(255, r)) << 16)
                | (Math.max(0, Math.min(255, g)) << 8)
                | Math.max(0, Math.min(255, bl));
    }
}
