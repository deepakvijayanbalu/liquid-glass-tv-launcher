package com.gathin.tvhome;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

/** Draws the tvOS / visionOS style translucent dock band behind the first (dock) row. */
public class DockDecoration extends RecyclerView.ItemDecoration {

    private final int dockSize;
    private final float density;
    private final Paint band = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint topRefract = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint spotGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private final float namesRoom;
    private final boolean lightGlass;
    private final boolean evenPadding;
    private float shaderTop = Float.NaN, shaderBottom = Float.NaN;
    private final boolean bandVisible;
    private final boolean singleRow;
    private final boolean bandAll;

    private boolean hudMode;
    private int hudRgb = 0xE50914;
    private int hudBrightRgb = 0xFF9EA3;
    private float focusBeamX = Float.NaN;
    private float focusBeamW;

    DockDecoration(int dockSize, float density, boolean translucent, boolean names, int opacity, boolean lightGlass,
                   boolean evenPadding, boolean bandVisible, boolean singleRow, boolean bandAll) {
        this.dockSize = dockSize;
        this.singleRow = singleRow;
        this.bandAll = singleRow && bandAll;
        this.density = density;
        this.namesRoom = names ? 22 * density : 0;
        this.lightGlass = lightGlass;
        this.evenPadding = evenPadding;
        this.bandVisible = bandVisible;
        band.setColor(translucent ? 0x8C121014 : (Math.round(opacity * 2.55f) << 24) | 0x141416);
        edge.setStyle(Paint.Style.STROKE);
        edge.setStrokeWidth(density);
        edge.setColor(lightGlass ? 0x38FFFFFF : translucent ? 0x26FFFFFF : 0x1FFFFFFF);
        topRefract.setStyle(Paint.Style.STROKE);
        topRefract.setStrokeWidth(1.5f * density);
        spotGlow.setStyle(Paint.Style.FILL);
    }

    void setHudStyle(boolean enabled, int color) {
        hudMode = enabled;
        hudRgb = color & 0xFFFFFF;
        int r = (hudRgb >> 16) & 0xFF, g = (hudRgb >> 8) & 0xFF, b = hudRgb & 0xFF;
        hudBrightRgb = (Math.min(255, r + (255 - r) * 6 / 10) << 16)
                | (Math.min(255, g + (255 - g) * 6 / 10) << 8)
                | Math.min(255, b + (255 - b) * 6 / 10);
        shaderTop = Float.NaN;
    }

    /** Updates the refractive dock highlight to match the currently focused app's blended accent palette. */
    void setDynamicAccent(int color) {
        if (!hudMode) return;
        int next = color & 0xFFFFFF;
        if (next == hudRgb) return;
        hudRgb = next;
        int r = (hudRgb >> 16) & 0xFF, g = (hudRgb >> 8) & 0xFF, b = hudRgb & 0xFF;
        hudBrightRgb = (Math.min(255, r + (255 - r) * 6 / 10) << 16)
                | (Math.min(255, g + (255 - g) * 6 / 10) << 8)
                | Math.min(255, b + (255 - b) * 6 / 10);
        shaderTop = Float.NaN;
    }

    void setFocusBeam(float centerXInRecycler, float tileWidthPx) {
        focusBeamX = centerXInRecycler;
        focusBeamW = tileWidthPx;
    }

    static float radiusPx(float tileRadiusPx, float paddingPx) {
        return tileRadiusPx + paddingPx;
    }

    static float evenPaddingPx(int innerWidthPx, int columns, int tileWidthPx, float roomPx) {
        float gap = columns > 0 ? innerWidthPx / (float) columns - tileWidthPx : 0f;
        return Math.max(0f, Math.min(gap, roomPx));
    }

    @Override
    public void getItemOffsets(@NonNull Rect outRect, @NonNull View view, @NonNull RecyclerView parent,
                               @NonNull RecyclerView.State state) {
        int pos = parent.getChildAdapterPosition(view);
        if (pos >= 0 && (singleRow || pos < dockSize)) {
            outRect.top = (int) (6 * density);
            outRect.bottom = (int) (12 * density);
        }
    }

    @Override
    public void onDraw(@NonNull Canvas c, @NonNull RecyclerView parent, @NonNull RecyclerView.State state) {
        if (!bandVisible) return;
        boolean any = false;
        int cardWidth = 0;
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            int pos = parent.getChildAdapterPosition(child);
            if (pos < 0 || (!bandAll && pos >= dockSize)) continue;
            RecyclerView.ViewHolder vh = parent.getChildViewHolder(child);
            View card = vh instanceof AppAdapter.Holder ? ((AppAdapter.Holder) vh).card : child.findViewById(R.id.card);
            if (card == null) continue;
            float l = child.getLeft() + card.getLeft();
            float t = child.getTop() + card.getTop() + child.getTranslationY();
            float r = l + card.getWidth();
            float b = t + card.getHeight();
            cardWidth = card.getWidth();
            if (!any) {
                rect.set(l, t, r, b);
                any = true;
            } else {
                rect.union(l, t, r, b);
            }
        }
        if (!any) return;
        float pad = 14 * density;
        float sidePad = 22 * density;
        float side = Math.max(0f, Math.min(sidePad, Math.min(rect.left, parent.getWidth() - rect.right) - density));
        float radius = AppAdapter.cornerRadius(cardWidth, density);
        if (evenPadding) {
            int inner = parent.getWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
            float room = (singleRow ? rect.top : Math.min(rect.top, Math.min(rect.left, parent.getWidth() - rect.right))) - density;
            float even = evenPaddingPx(inner, dockSize, cardWidth, room);
            rect.inset(-even, -even);
            radius = radiusPx(radius, even);
        } else {
            rect.inset(singleRow ? -sidePad : -side, -pad);
            radius = 28 * density;
        }
        if (singleRow) {
            rect.left = Math.max(rect.left, density);
            rect.right = Math.min(rect.right, parent.getWidth() - density);
        }
        rect.bottom += namesRoom;

        if (hudMode) {
            drawLiquidGlassDock(c, radius);
            return;
        }

        if (lightGlass && (rect.top != shaderTop || rect.bottom != shaderBottom)) {
            band.setShader(new LinearGradient(0, rect.top, 0, rect.bottom, 0x24FFFFFF, 0x0DFFFFFF,
                    Shader.TileMode.CLAMP));
            shaderTop = rect.top;
            shaderBottom = rect.bottom;
        }
        c.drawRoundRect(rect, radius, radius, band);
        c.drawRoundRect(rect, radius, radius, edge);
    }

    /** 2026 Refractive Liquid Glass dock capsule with live moving rim sheen & diffused floor reflection. */
    private void drawLiquidGlassDock(Canvas c, float radius) {
        if (rect.top != shaderTop || rect.bottom != shaderBottom) {
            int topRgb = (((hudRgb >> 16) & 0xFF) / 10 << 16) | (((hudRgb >> 8) & 0xFF) / 10 << 8) | ((hudRgb & 0xFF) / 10);
            band.setShader(new LinearGradient(0, rect.top, 0, rect.bottom,
                    (0xCC << 24) | topRgb, 0xB8080406, Shader.TileMode.CLAMP));
            edge.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                    new int[]{(0x42 << 24) | hudBrightRgb, 0x22FFFFFF, (0x38 << 24) | hudRgb},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            edge.setStrokeWidth(1.15f * density);
            shaderTop = rect.top;
            shaderBottom = rect.bottom;
        }

        c.drawRoundRect(rect, radius, radius, band);

        // Diffused crimson reflection + flowing optical rim refraction directly aligned to the focused tile
        if (!Float.isNaN(focusBeamX) && focusBeamW > 0f) {
            float glowR = Math.max(focusBeamW * 1.05f, 105f * density);
            spotGlow.setShader(new RadialGradient(
                    focusBeamX, rect.bottom, glowR,
                    new int[]{(0x44 << 24) | hudRgb, (0x18 << 24) | hudRgb, 0x00000000},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            c.save();
            c.clipRect(rect);
            c.drawRoundRect(rect, radius, radius, spotGlow);
            c.restore();

            // Moving optical specular highlight gliding along the top glass rim above the focused tile
            float span = Math.max(focusBeamW * 1.4f, 140f * density);
            topRefract.setShader(new LinearGradient(
                    focusBeamX - span, rect.top, focusBeamX + span, rect.top,
                    new int[]{0x00000000, (0x78 << 24) | hudBrightRgb, 0x00000000},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            c.save();
            c.clipRect(rect.left, rect.top - 2f * density, rect.right, rect.top + radius);
            c.drawRoundRect(rect, radius, radius, topRefract);
            c.restore();
        }

        c.drawRoundRect(rect, radius, radius, edge);
    }
}
