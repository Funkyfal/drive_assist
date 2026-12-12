package com.geely.modehelper;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * Wi-Fi status icon drawn with Canvas for the top overlay bar:
 * - off: dimmed arcs with a diagonal slash
 * - on, disconnected: dimmed arcs + dot
 * - connected: arcs lit according to signal level (0..4)
 */
final class WifiIconView extends View {
    private static final int BRIGHT = 0xFFFFFFFF;
    private static final int DIM = 0x55FFFFFF;
    private static final int OFF_DIM = 0x88CCCCCC;

    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint slashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private int heightPx = 26;
    private boolean enabled;
    private boolean connected;
    private int level;

    WifiIconView(Context c) {
        super(c);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.ROUND);
        dotPaint.setStyle(Paint.Style.FILL);
        slashPaint.setStyle(Paint.Style.STROKE);
        slashPaint.setStrokeCap(Paint.Cap.ROUND);
        shadowPaint.setStyle(Paint.Style.STROKE);
        shadowPaint.setStrokeCap(Paint.Cap.ROUND);
        shadowPaint.setColor(0x88000000);
    }

    void setIconHeight(int px) {
        int h = Math.max(14, px);
        if (h != heightPx) {
            heightPx = h;
            requestLayout();
            invalidate();
        }
    }

    void setState(boolean enabled, boolean connected, int level) {
        int clamped = Math.max(0, Math.min(4, level));
        if (enabled != this.enabled || connected != this.connected || clamped != this.level) {
            this.enabled = enabled;
            this.connected = connected;
            this.level = clamped;
            invalidate();
        }
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(Math.round(heightPx * 1.35f), heightPx);
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth();
        float h = getHeight();
        float cx = w * 0.5f;
        float cy = h * 0.86f;
        float sw = Math.max(2f, h * 0.105f);
        arcPaint.setStrokeWidth(sw);
        slashPaint.setStrokeWidth(sw * 0.95f);
        shadowPaint.setStrokeWidth(sw + 1.5f);

        float[] radii = {h * 0.28f, h * 0.50f, h * 0.72f};
        for (int i = 0; i < radii.length; i++) {
            float r = radii[i];
            oval.set(cx - r, cy - r, cx + r, cy + r);
            c.drawArc(oval, -135f, 90f, false, shadowPaint);
            boolean lit = enabled && connected && level >= (i + 2);
            arcPaint.setColor(!enabled ? OFF_DIM : (lit ? BRIGHT : DIM));
            c.drawArc(oval, -135f, 90f, false, arcPaint);
        }

        float dotR = Math.max(1.8f, h * 0.085f);
        dotPaint.setColor(!enabled ? OFF_DIM : (connected ? BRIGHT : DIM));
        c.drawCircle(cx, cy - dotR * 0.4f, dotR, dotPaint);

        if (!enabled) {
            float padX = w * 0.18f;
            float padY = h * 0.14f;
            c.drawLine(padX, h - padY, w - padX, padY, shadowPaint);
            slashPaint.setColor(BRIGHT);
            c.drawLine(padX, h - padY, w - padX, padY, slashPaint);
        }
    }
}
