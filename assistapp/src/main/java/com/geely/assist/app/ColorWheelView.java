package com.geely.assist.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.MotionEvent;
import android.view.View;

/**
 * Interactive circular HSV/RGB color wheel for picking widget background tint.
 * Center = white (low saturation), rim = full-saturation rainbow hue.
 */
final class ColorWheelView extends View {
    interface OnColorChangeListener {
        void onColorChanged(int rgb, boolean finished);
    }

    private final Paint wheelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbStroke = new Paint(Paint.ANTI_ALIAS_FLAG);

    private OnColorChangeListener listener;
    private float hue = 215f;
    private float sat = 0.25f;
    private float cx, cy, radius;
    private boolean hasSelection = false;

    ColorWheelView(Context ctx) {
        super(ctx);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        rimPaint.setStyle(Paint.Style.STROKE);
        rimPaint.setStrokeWidth(AppTheme.dp(ctx, 2));
        rimPaint.setColor(0x44FFFFFF);

        thumbFill.setStyle(Paint.Style.FILL);
        thumbStroke.setStyle(Paint.Style.STROKE);
        thumbStroke.setStrokeWidth(AppTheme.dp(ctx, 3));
        thumbStroke.setColor(Color.WHITE);
    }

    void setOnColorChangeListener(OnColorChangeListener l) {
        this.listener = l;
    }

    void setSelectedRgb(int rgb) {
        if (rgb < 0) {
            hasSelection = false;
            invalidate();
            return;
        }
        float[] hsv = new float[3];
        Color.colorToHSV(0xFF000000 | (rgb & 0x00FFFFFF), hsv);
        hue = hsv[0];
        sat = hsv[1];
        hasSelection = true;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        cx = w * 0.5f;
        cy = h * 0.5f;
        radius = Math.max(1f, Math.min(w, h) * 0.5f - AppTheme.dp(getContext(), 10));

        int[] hues = {
                0xFFFF0000, 0xFFFFFF00, 0xFF00FF00, 0xFF00FFFF,
                0xFF0000FF, 0xFFFF00FF, 0xFFFF0000
        };
        Shader sweep = new SweepGradient(cx, cy, hues, null);
        Shader radial = new RadialGradient(cx, cy, radius,
                0xFFFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
        wheelPaint.setShader(new ComposeShader(sweep, radial, PorterDuff.Mode.SRC_OVER));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (radius <= 1f) return;
        canvas.drawCircle(cx, cy, radius, wheelPaint);
        canvas.drawCircle(cx, cy, radius, rimPaint);

        if (hasSelection) {
            double rad = Math.toRadians(hue);
            float tx = cx + (float) (Math.cos(rad) * sat * radius);
            float ty = cy + (float) (Math.sin(rad) * sat * radius);
            int c = Color.HSVToColor(new float[] { hue, sat, 0.85f });
            thumbFill.setColor(c);
            float tr = AppTheme.dp(getContext(), 10);
            canvas.drawCircle(tx, ty, tr, thumbFill);
            canvas.drawCircle(tx, ty, tr, thumbStroke);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(action != MotionEvent.ACTION_UP);
            float dx = event.getX() - cx;
            float dy = event.getY() - cy;
            float dist = (float) Math.hypot(dx, dy);
            sat = Math.max(0f, Math.min(1f, dist / radius));
            float deg = (float) Math.toDegrees(Math.atan2(dy, dx));
            if (deg < 0f) deg += 360f;
            hue = deg;
            hasSelection = true;
            // Slightly deeper value (0.58..0.88) so widget tint stays rich & readable behind white text
            float val = 0.45f + (1f - sat) * 0.45f;
            int rgb = Color.HSVToColor(new float[] { hue, sat, val }) & 0x00FFFFFF;
            invalidate();
            if (listener != null) {
                listener.onColorChanged(rgb, action == MotionEvent.ACTION_UP);
            }
            return true;
        }
        return super.onTouchEvent(event);
    }
}
