package com.geely.modehelper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** A battery drawn with Canvas: outline, small terminal, fill, and optional centered percentage text. */
final class BatteryIconView extends View {
    private static final int GREEN = 0xFF4CD964, RED = 0xFFFF3B30, WHITE = 0xFFFFFFFF;

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint solid = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int heightPx = 28;
    private float fraction;
    private boolean low;
    private String insideText = "";

    BatteryIconView(Context c) {
        super(c);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setColor(WHITE);
        solid.setStyle(Paint.Style.FILL);
        textPaint.setColor(WHITE);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setShadowLayer(2.5f, 0f, 0f, 0xCC000000);
    }

    void setInsideText(String text) {
        String clean = text == null ? "" : text;
        if (!clean.equals(insideText)) {
            insideText = clean;
            invalidate();
        }
    }

    /** Sets the drawn height in pixels; the width follows. */
    void setIconHeight(int px) {
        int h = Math.max(12, px);
        if (h != heightPx) {
            heightPx = h;
            requestLayout();
            invalidate();
        }
    }

    void setCharge(float fraction, boolean low) {
        if (fraction != this.fraction || low != this.low) {
            this.fraction = fraction;
            this.low = low;
            invalidate();
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(Math.round(heightPx * 2.3f), heightPx);
    }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight();
        float w = getWidth();
        float sw = Math.max(2f, h * 0.1f);
        float nubW = h * 0.15f;
        float bodyR = w - nubW;
        stroke.setStrokeWidth(sw);

        rect.set(sw / 2, sw / 2, bodyR - sw / 2, h - sw / 2);
        c.drawRoundRect(rect, h * 0.18f, h * 0.18f, stroke);

        solid.setColor(WHITE);
        rect.set(bodyR, h * 0.3f, w, h * 0.7f);
        c.drawRoundRect(rect, 2f, 2f, solid);

        float pad = sw * 1.6f;
        float left = sw / 2 + pad;
        float right = bodyR - sw / 2 - pad;
        float fillW = (right - left) * fraction;
        if (fillW > 0f) {
            solid.setColor(low ? RED : GREEN);
            rect.set(left, sw / 2 + pad, left + fillW, h - sw / 2 - pad);
            c.drawRoundRect(rect, 3f, 3f, solid);
        }

        if (!insideText.isEmpty()) {
            textPaint.setTextSize(h * 0.62f);
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float cy = (h - fm.ascent - fm.descent) * 0.5f;
            c.drawText(insideText, bodyR * 0.5f, cy, textPaint);
        }
    }
}