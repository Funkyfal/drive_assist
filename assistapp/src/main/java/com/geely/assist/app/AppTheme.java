package com.geely.assist.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.renderscript.Allocation;
import android.renderscript.Element;
import android.renderscript.RenderScript;
import android.renderscript.ScriptIntrinsicBlur;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.SeekBar;
import android.widget.Switch;

/**
 * Central theme, smooth typography/icon stroke weight (0..100), and tile-label settings.
 *
 * - Dark theme: iOS Dark Mode (#0A0A0C / #1C1C1E / #2C2C2E / #0A84FF)
 * - Light theme: Frosted translucent glass cards with subtle border, crisp white widget text,
 *   and soft sky-blue accent (#38BDF8 / #2997FF)
 * - Heat toggles: dark recessed glass surface + subtle warm border + orange icon stroke
 */
final class AppTheme {
    static final String KEY_THEME_MODE = "theme_mode";         // "auto" | "dark" | "light"
    static final String KEY_WEIGHT_PCT = "stroke_weight_pct";  // 0..100 (default 45)
    static final String KEY_TILE_LABELS = "show_tile_labels";  // false=icons only, true=icons+text
    static final String KEY_CLOCK_SECS = "show_clock_seconds"; // true=HH:mm:ss, false=HH:mm
    static final String KEY_CLOCK_SCALE = "clock_scale_pct";   // 60..180 (default 100)
    static final String KEY_WIDGET_TINT = "widget_tint_rgb";   // -1 = theme default, else 0x00RRGGBB
    static final String KEY_WIDGET_OPACITY = "widget_opacity"; // -1 = theme default, else 0..100
    static final String KEY_WIDGET_RADIUS = "widget_radius";   // 6..32 dp (default 18)
    static final String KEY_WIDGET_BORDER = "widget_border";   // -1 = theme default, else 0..100
    static final String KEY_CLOCK_TRANSPARENT = "clock_transparent";
    static final String KEY_CHARGE_TRANSPARENT = "charge_transparent";
    static final String KEY_SPEED_TRANSPARENT = "speed_transparent";
    static final String KEY_WIDGET_TEXT_MODE = "widget_text_mode"; // "auto" | "white" | "black"
    static final String KEY_LIQUID_GLASS = "liquid_glass";

    private static final class StyleProfile {
        int tintRgb = -1;
        int opacityPct = -1;
        int radiusDp = 18;
        int borderPct = -1;
        String textMode;
        boolean clockTransparent = false;
        boolean chargeTransparent = false;
        boolean speedTransparent = false;
        boolean liquidGlass = false;

        StyleProfile(String defaultTextMode) {
            this.textMode = defaultTextMode;
        }
    }

    private static final StyleProfile darkStyle = new StyleProfile("auto");
    private static final StyleProfile lightStyle = new StyleProfile("white");

    static volatile String mode = "auto";
    static volatile boolean carDark = true;
    static volatile boolean dark = true;
    static volatile boolean wallpaperActive = false;
    static volatile int weightPct = 45;
    static volatile boolean showTileLabels = false;
    static volatile int clockScalePct = 100;
    static volatile boolean showClockSeconds = true;
    static volatile int widgetTintRgb = -1;
    static volatile int widgetOpacityPct = -1;
    static volatile int widgetRadiusDp = 18;
    static volatile int widgetBorderPct = -1;
    static volatile boolean clockTransparent = false;
    static volatile boolean chargeTransparent = false;
    static volatile boolean speedTransparent = false;
    static volatile String widgetTextMode = "auto";
    static volatile boolean liquidGlass = false;

    /** Pre-blurred low-res copy of the active wallpaper for 60fps frosted-glass widgets. */
    static volatile Bitmap blurredWallpaper = null;
    static volatile int screenW = 1920;
    static volatile int screenH = 1080;

    // Dashboard & Widget colors
    static int bg;
    static int card;
    static int cardGlass;
    static int cardBorder;
    static int subcard;
    static int button;
    static int accent;
    static int accentFg;
    static int accentSoftBg;
    static int text;         // widget & primary text
    static int muted;        // widget secondary text

    // Settings screen colors (exact Geely Flyme Auto style)
    static final int GEELY_BLUE = 0xFF1366F5;
    static int settingsBg;
    static int settingsPanel;
    static int settingsRow;
    static int settingsText;
    static int settingsMuted;
    static int settingsDivider;
    static int settingsGoodBg;
    static int settingsGoodText;

    // Semantic status colors
    static int good;
    static int goodBg;
    static int cool;
    static int coolBg;
    static int warm;
    static int heatActiveBg;
    static int heatActiveBorder;
    static int bad;
    static int badBg;

    static {
        applyDarkPalette();
    }

    private AppTheme() { }

    private static String k(String base, boolean isDark) {
        return base + (isDark ? "_dark" : "_light");
    }

    private static StyleProfile activeProfile() {
        return dark ? darkStyle : lightStyle;
    }

    private static void syncFromActiveProfile() {
        StyleProfile p = activeProfile();
        widgetTintRgb = p.tintRgb;
        widgetOpacityPct = p.opacityPct;
        widgetRadiusDp = p.radiusDp;
        widgetBorderPct = p.borderPct;
        widgetTextMode = p.textMode;
        clockTransparent = p.clockTransparent;
        chargeTransparent = p.chargeTransparent;
        speedTransparent = p.speedTransparent;
        liquidGlass = p.liquidGlass;
    }

    static void load(SharedPreferences prefs) {
        mode = prefs.getString(KEY_THEME_MODE, "auto");
        weightPct = Math.max(0, Math.min(100, prefs.getInt(KEY_WEIGHT_PCT, 45)));
        showTileLabels = prefs.getBoolean(KEY_TILE_LABELS, false);
        showClockSeconds = prefs.getBoolean(KEY_CLOCK_SECS, true);
        clockScalePct = Math.max(60, Math.min(180, prefs.getInt(KEY_CLOCK_SCALE, 100)));

        boolean legacyClkTr = prefs.getBoolean(KEY_CLOCK_TRANSPARENT, false);
        boolean legacyChgTr = prefs.getBoolean(KEY_CHARGE_TRANSPARENT, false);
        boolean legacySpdTr = prefs.getBoolean(KEY_SPEED_TRANSPARENT, false);

        // Dark profile (with fallback to legacy shared keys so existing dark setups survive upgrade)
        darkStyle.tintRgb = prefs.contains(k(KEY_WIDGET_TINT, true))
                ? prefs.getInt(k(KEY_WIDGET_TINT, true), -1)
                : prefs.getInt(KEY_WIDGET_TINT, -1);
        darkStyle.opacityPct = prefs.contains(k(KEY_WIDGET_OPACITY, true))
                ? prefs.getInt(k(KEY_WIDGET_OPACITY, true), -1)
                : prefs.getInt(KEY_WIDGET_OPACITY, -1);
        darkStyle.radiusDp = Math.max(6, Math.min(32, prefs.contains(k(KEY_WIDGET_RADIUS, true))
                ? prefs.getInt(k(KEY_WIDGET_RADIUS, true), 18)
                : prefs.getInt(KEY_WIDGET_RADIUS, 18)));
        darkStyle.borderPct = prefs.contains(k(KEY_WIDGET_BORDER, true))
                ? prefs.getInt(k(KEY_WIDGET_BORDER, true), -1)
                : prefs.getInt(KEY_WIDGET_BORDER, -1);
        darkStyle.textMode = prefs.contains(k(KEY_WIDGET_TEXT_MODE, true))
                ? prefs.getString(k(KEY_WIDGET_TEXT_MODE, true), "auto")
                : prefs.getString(KEY_WIDGET_TEXT_MODE, "auto");
        darkStyle.clockTransparent = prefs.contains(k(KEY_CLOCK_TRANSPARENT, true))
                ? prefs.getBoolean(k(KEY_CLOCK_TRANSPARENT, true), false) : legacyClkTr;
        darkStyle.chargeTransparent = prefs.contains(k(KEY_CHARGE_TRANSPARENT, true))
                ? prefs.getBoolean(k(KEY_CHARGE_TRANSPARENT, true), false) : legacyChgTr;
        darkStyle.speedTransparent = prefs.contains(k(KEY_SPEED_TRANSPARENT, true))
                ? prefs.getBoolean(k(KEY_SPEED_TRANSPARENT, true), false) : legacySpdTr;
        darkStyle.liquidGlass = prefs.getBoolean(k(KEY_LIQUID_GLASS, true), false);

        // Light profile (independent defaults: 10% opacity, 15% border, white text)
        lightStyle.tintRgb = prefs.getInt(k(KEY_WIDGET_TINT, false), -1);
        lightStyle.opacityPct = prefs.getInt(k(KEY_WIDGET_OPACITY, false), -1);
        lightStyle.radiusDp = Math.max(6, Math.min(32, prefs.getInt(k(KEY_WIDGET_RADIUS, false), 18)));
        lightStyle.borderPct = prefs.getInt(k(KEY_WIDGET_BORDER, false), -1);
        lightStyle.textMode = prefs.getString(k(KEY_WIDGET_TEXT_MODE, false), "white");
        lightStyle.clockTransparent = prefs.contains(k(KEY_CLOCK_TRANSPARENT, false))
                ? prefs.getBoolean(k(KEY_CLOCK_TRANSPARENT, false), false) : legacyClkTr;
        lightStyle.chargeTransparent = prefs.contains(k(KEY_CHARGE_TRANSPARENT, false))
                ? prefs.getBoolean(k(KEY_CHARGE_TRANSPARENT, false), false) : legacyChgTr;
        lightStyle.speedTransparent = prefs.contains(k(KEY_SPEED_TRANSPARENT, false))
                ? prefs.getBoolean(k(KEY_SPEED_TRANSPARENT, false), false) : legacySpdTr;
        lightStyle.liquidGlass = prefs.getBoolean(k(KEY_LIQUID_GLASS, false), false);

        resolve();
    }

    static boolean updateCarDark(boolean isCarDark) {
        carDark = isCarDark;
        boolean prev = dark;
        resolve();
        return prev != dark;
    }

    static void setMode(SharedPreferences prefs, String newMode) {
        mode = newMode;
        prefs.edit().putString(KEY_THEME_MODE, newMode).apply();
        resolve();
    }

    static void setWeightPct(SharedPreferences prefs, int pct) {
        weightPct = Math.max(0, Math.min(100, pct));
        prefs.edit().putInt(KEY_WEIGHT_PCT, weightPct).apply();
    }

    static void setShowTileLabels(SharedPreferences prefs, boolean show) {
        showTileLabels = show;
        prefs.edit().putBoolean(KEY_TILE_LABELS, show).apply();
    }

    static void setShowClockSeconds(SharedPreferences prefs, boolean show) {
        showClockSeconds = show;
        prefs.edit().putBoolean(KEY_CLOCK_SECS, show).apply();
    }

    static void setClockScalePct(SharedPreferences prefs, int pct) {
        clockScalePct = Math.max(60, Math.min(180, pct));
        prefs.edit().putInt(KEY_CLOCK_SCALE, clockScalePct).apply();
    }

    static void setWidgetTintRgb(SharedPreferences prefs, int rgb) {
        int val = rgb < 0 ? -1 : (rgb & 0x00FFFFFF);
        activeProfile().tintRgb = val;
        widgetTintRgb = val;
        prefs.edit().putInt(k(KEY_WIDGET_TINT, dark), val).commit();
    }

    static void setWidgetOpacityPct(SharedPreferences prefs, int pct) {
        int val = pct < 0 ? -1 : Math.max(0, Math.min(100, pct));
        activeProfile().opacityPct = val;
        widgetOpacityPct = val;
        prefs.edit().putInt(k(KEY_WIDGET_OPACITY, dark), val).commit();
    }

    static void setWidgetRadiusDp(SharedPreferences prefs, int rDp) {
        int val = Math.max(6, Math.min(32, rDp));
        activeProfile().radiusDp = val;
        widgetRadiusDp = val;
        prefs.edit().putInt(k(KEY_WIDGET_RADIUS, dark), val).commit();
    }

    static void setWidgetBorderPct(SharedPreferences prefs, int pct) {
        int val = pct < 0 ? -1 : Math.max(0, Math.min(100, pct));
        activeProfile().borderPct = val;
        widgetBorderPct = val;
        prefs.edit().putInt(k(KEY_WIDGET_BORDER, dark), val).commit();
    }

    static void setClockTransparent(SharedPreferences prefs, boolean on) {
        activeProfile().clockTransparent = on;
        clockTransparent = on;
        prefs.edit().putBoolean(k(KEY_CLOCK_TRANSPARENT, dark), on).commit();
    }

    static void setChargeTransparent(SharedPreferences prefs, boolean on) {
        activeProfile().chargeTransparent = on;
        chargeTransparent = on;
        prefs.edit().putBoolean(k(KEY_CHARGE_TRANSPARENT, dark), on).commit();
    }

    static void setSpeedTransparent(SharedPreferences prefs, boolean on) {
        activeProfile().speedTransparent = on;
        speedTransparent = on;
        prefs.edit().putBoolean(k(KEY_SPEED_TRANSPARENT, dark), on).commit();
    }

    static void setWidgetTextMode(SharedPreferences prefs, String m) {
        String val = ("white".equals(m) || "black".equals(m)) ? m : "auto";
        activeProfile().textMode = val;
        widgetTextMode = val;
        prefs.edit().putString(k(KEY_WIDGET_TEXT_MODE, dark), val).commit();
        resolve();
    }

    static void setLiquidGlass(SharedPreferences prefs, boolean on) {
        activeProfile().liquidGlass = on;
        liquidGlass = on;
        prefs.edit().putBoolean(k(KEY_LIQUID_GLASS, dark), on).commit();
    }

    static void resetWidgetStyle(SharedPreferences prefs) {
        StyleProfile p = activeProfile();
        p.tintRgb = -1;
        p.opacityPct = -1;
        p.radiusDp = 18;
        p.borderPct = -1;
        p.textMode = dark ? "auto" : "white";
        p.clockTransparent = false;
        p.chargeTransparent = false;
        p.speedTransparent = false;
        p.liquidGlass = false;
        SharedPreferences.Editor ed = prefs.edit()
                .remove(k(KEY_WIDGET_TINT, dark))
                .remove(k(KEY_WIDGET_OPACITY, dark))
                .remove(k(KEY_WIDGET_RADIUS, dark))
                .remove(k(KEY_WIDGET_BORDER, dark))
                .remove(k(KEY_WIDGET_TEXT_MODE, dark))
                .remove(k(KEY_CLOCK_TRANSPARENT, dark))
                .remove(k(KEY_CHARGE_TRANSPARENT, dark))
                .remove(k(KEY_SPEED_TRANSPARENT, dark))
                .remove(k(KEY_LIQUID_GLASS, dark));
        if (dark) {
            ed.remove(KEY_WIDGET_TINT)
              .remove(KEY_WIDGET_OPACITY)
              .remove(KEY_WIDGET_RADIUS)
              .remove(KEY_WIDGET_BORDER)
              .remove(KEY_WIDGET_TEXT_MODE)
              .remove(KEY_CLOCK_TRANSPARENT)
              .remove(KEY_CHARGE_TRANSPARENT)
              .remove(KEY_SPEED_TRANSPARENT);
        }
        ed.commit();
        resolve();
    }

    static int effectiveOpacityPct() {
        if (widgetOpacityPct >= 0) return widgetOpacityPct;
        int defColor = wallpaperActive ? cardGlass : card;
        return Math.round(((defColor >>> 24) / 255f) * 100f);
    }

    static int effectiveBorderPct() {
        if (widgetBorderPct >= 0) return widgetBorderPct;
        return Math.round(((cardBorder >>> 24) / 255f) * 100f);
    }

    static void resolve() {
        if ("light".equals(mode)) dark = false;
        else if ("dark".equals(mode)) dark = true;
        else dark = carDark;

        syncFromActiveProfile();

        if (dark) applyDarkPalette();
        else applyLightPalette();

        if ("white".equals(widgetTextMode)) {
            text = 0xFFFFFFFF;
            muted = 0xCCFFFFFF;
        } else if ("black".equals(widgetTextMode)) {
            text = 0xFF141922;
            muted = 0xFF4B5563;
        }
    }

    private static void applyDarkPalette() {
        // iOS Dark Mode palette
        bg = 0xFF0B0D11;
        card = 0xFF1C1C1E;
        cardGlass = 0xB81C1C1E;
        cardBorder = 0x28FFFFFF;
        subcard = 0xFF2C2C2E;
        button = 0xFF3A3A3C;
        accent = 0xFF0A84FF;          // iOS System Blue
        accentFg = Color.WHITE;
        accentSoftBg = 0x330A84FF;
        text = 0xFFFFFFFF;
        muted = 0xCCFFFFFF;

        // Flyme Auto dark settings
        settingsBg = 0xFF151920;
        settingsPanel = 0xFF202630;
        settingsRow = 0xFF202630;
        settingsText = 0xFFF2F4F8;
        settingsMuted = 0xFF8C97A4;
        settingsDivider = 0x1AFFFFFF;
        settingsGoodBg = 0xFF173624;
        settingsGoodText = 0xFF4ADE80;

        good = 0xFF30D158;
        goodBg = 0x3314261B;
        cool = 0xFF64D2FF;
        coolBg = 0x33122736;
        warm = 0xFFFF9F0A;
        heatActiveBg = 0xCC111316;    // subtly darkened surface
        heatActiveBorder = 0x88FF9F0A;
        bad = 0xFFFF453A;
        badBg = 0x33FF453A;
    }

    private static void applyLightPalette() {
        // Ultra-clear frosted glass Light Theme (defaults: 10% opacity, 15% border, white text).
        bg = 0xFFDCE4EE;              // clean airy silver-blue base when no photo wallpaper is set
        card = 0x1AF8FAFC;            // 10% frosted white glass
        cardGlass = 0x1AF8FAFC;       // 10% translucent frosted glass over blurred wallpaper
        cardBorder = 0x26FFFFFF;      // 15% specular glass rim
        subcard = 0x24FFFFFF;         // subtle frosted pill
        button = 0x33FFFFFF;
        accent = 0xFF1366F5;          // crisp Geely Royal Blue
        accentFg = Color.WHITE;
        accentSoftBg = 0x241366F5;
        text = 0xFFFFFFFF;            // crisp white text & icons by default in Light Theme
        muted = 0xCCFFFFFF;           // translucent white secondary text

        // Flyme Auto light settings (matching Geely settings.png)
        settingsBg = 0xFFDFE4EC;
        settingsPanel = 0xFFFFFFFF;
        settingsRow = 0xFFF1F5F9;
        settingsText = 0xFF1B2028;
        settingsMuted = 0xFF6B7380;
        settingsDivider = 0x18000000;
        settingsGoodBg = 0xFFDDF5E6;
        settingsGoodText = 0xFF15803D;

        good = 0xFF16A34A;
        goodBg = 0x2616A34A;
        cool = 0xFF0284C7;
        coolBg = 0x220284C7;
        warm = 0xFFEA580C;
        heatActiveBg = 0xD8FFF3E6;    // warm frosted peach-glass when heat is ON
        heatActiveBorder = 0xCCEA580C;
        bad = 0xFFDC2626;
        badBg = 0x22DC2626;
    }

    static int cardSurface() {
        int base = wallpaperActive ? cardGlass : card;
        int rgb = widgetTintRgb >= 0 ? (widgetTintRgb & 0x00FFFFFF) : (base & 0x00FFFFFF);
        int alpha = widgetOpacityPct >= 0
                ? Math.round((widgetOpacityPct / 100f) * 255f)
                : (base >>> 24);
        return (Math.max(0, Math.min(255, alpha)) << 24) | rgb;
    }

    static int effectiveCardBorder() {
        int rgb = widgetTintRgb >= 0 ? blendTowardWhite(widgetTintRgb, 0.55f) : (cardBorder & 0x00FFFFFF);
        int alpha = widgetBorderPct >= 0
                ? Math.round((widgetBorderPct / 100f) * 255f)
                : (cardBorder >>> 24);
        return (Math.max(0, Math.min(255, alpha)) << 24) | rgb;
    }

    private static int blendTowardWhite(int rgb, float amt) {
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;
        r = Math.min(255, Math.round(r + (255 - r) * amt));
        g = Math.min(255, Math.round(g + (255 - g) * amt));
        b = Math.min(255, Math.round(b + (255 - b) * amt));
        return (r << 16) | (g << 8) | b;
    }

    /** Generates a fast 1/6-scale RenderScript blurred copy of the wallpaper for frosted-glass widgets. */
    static Bitmap createBlurredWallpaper(Context ctx, Bitmap src) {
        if (src == null || src.isRecycled()) return null;
        RenderScript rs = null;
        try {
            int w = Math.max(64, src.getWidth() / 6);
            int h = Math.max(36, src.getHeight() / 6);
            Bitmap small = Bitmap.createScaledBitmap(src, w, h, true);
            Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            rs = RenderScript.create(ctx.getApplicationContext());
            Allocation inAlloc = Allocation.createFromBitmap(rs, small);
            Allocation outAlloc = Allocation.createFromBitmap(rs, out);
            ScriptIntrinsicBlur blur = ScriptIntrinsicBlur.create(rs, Element.U8_4(rs));
            blur.setRadius(22f);
            blur.setInput(inAlloc);
            blur.forEach(outAlloc);
            outAlloc.copyTo(out);
            inAlloc.destroy();
            outAlloc.destroy();
            blur.destroy();
            if (small != src) small.recycle();
            return out;
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (rs != null) {
                try { rs.destroy(); } catch (Throwable ignored) { }
            }
        }
    }

    /** Creates a frosted-glass Drawable that blurs the wallpaper behind the widget when available. */
    static Drawable frostedCard(Context ctx, int tintColor, int borderColor, int radiusDp) {
        int r = (radiusDp == 18) ? widgetRadiusDp : radiusDp;
        return new FrostedGlassDrawable(ctx, tintColor, borderColor, dp(ctx, r));
    }

    static final class FrostedGlassDrawable extends Drawable {
        private final int tintColor;
        private final int borderColor;
        private final float radiusPx;
        private final float strokePx;
        private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Path clipPath = new Path();
        private final RectF boundsF = new RectF();
        private final Rect srcRect = new Rect();
        private final int[] loc = new int[2];
        private final boolean isLiquid;
        private int lastW = -1, lastH = -1;

        FrostedGlassDrawable(Context ctx, int tintColor, int borderColor, float radiusPx) {
            this.tintColor = tintColor;
            this.borderColor = borderColor;
            this.radiusPx = radiusPx;
            this.isLiquid = liquidGlass;
            this.strokePx = Math.max(1f, dp(ctx, isLiquid ? 2 : 1));
            tintPaint.setStyle(Paint.Style.FILL);
            if (isLiquid) {
                // Liquid Glass keeps tint more translucent so refraction & specular highlights shine
                int origA = (tintColor >>> 24);
                int lgA = Math.min(origA, dark ? 115 : 58);
                tintPaint.setColor((lgA << 24) | (tintColor & 0x00FFFFFF));
            } else {
                tintPaint.setColor(tintColor);
            }
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(strokePx);
            borderPaint.setColor(borderColor);
            sheenPaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(Math.max(1.5f, dp(ctx, 2)));
        }

        @Override public void draw(Canvas canvas) {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            boundsF.set(b);

            Bitmap blur = blurredWallpaper;
            int alpha = (tintPaint.getColor() >>> 24);
            Callback cb = getCallback();
            int save = canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(boundsF, radiusPx, radiusPx, Path.Direction.CW);
            canvas.clipPath(clipPath);

            // Draw blurred wallpaper slice whenever translucent (alpha < 250) and blur bitmap is ready
            if (blur != null && !blur.isRecycled() && alpha < 250 && (cb instanceof View) && screenW > 0 && screenH > 0) {
                ((View) cb).getLocationInWindow(loc);
                int bw = blur.getWidth();
                int bh = blur.getHeight();
                float sx = (float) bw / screenW;
                float sy = (float) bh / screenH;
                int l = Math.max(0, Math.min(bw - 1, Math.round(loc[0] * sx)));
                int t = Math.max(0, Math.min(bh - 1, Math.round(loc[1] * sy)));
                int r = Math.max(l + 1, Math.min(bw, Math.round((loc[0] + b.width()) * sx)));
                int bt = Math.max(t + 1, Math.min(bh, Math.round((loc[1] + b.height()) * sy)));
                srcRect.set(l, t, r, bt);
                canvas.drawBitmap(blur, srcRect, boundsF, bmpPaint);
                canvas.drawRect(boundsF, tintPaint);
            } else {
                canvas.drawRect(boundsF, tintPaint);
            }

            if (isLiquid) {
                if (lastW != b.width() || lastH != b.height()) {
                    lastW = b.width();
                    lastH = b.height();
                    // Diagonal Apple Liquid Glass refraction sheen
                    sheenPaint.setShader(new LinearGradient(
                            0f, 0f, lastW, lastH,
                            dark ? new int[]{ 0x42FFFFFF, 0x12A8D8FF, 0x05FFFFFF, 0x1E7DD3FC }
                                 : new int[]{ 0x62FFFFFF, 0x1CFFFFFF, 0x08FFFFFF, 0x2EE0F2FE },
                            new float[]{ 0f, 0.34f, 0.68f, 1f },
                            Shader.TileMode.CLAMP));
                    // Luminous outer glass rim gradient (bright top-left specular -> subtle bottom-right)
                    rimPaint.setShader(new LinearGradient(
                            0f, 0f, lastW * 0.65f, lastH,
                            dark ? new int[]{ 0x88FFFFFF, 0x26A8D8FF, 0x557DD3FC }
                                 : new int[]{ 0xBBFFFFFF, 0x38FFFFFF, 0x77BAE6FD },
                            new float[]{ 0f, 0.55f, 1f },
                            Shader.TileMode.CLAMP));
                }
                canvas.drawRect(boundsF, sheenPaint);
                canvas.restoreToCount(save);

                float half = rimPaint.getStrokeWidth() * 0.5f;
                boundsF.inset(half, half);
                canvas.drawRoundRect(boundsF, radiusPx, radiusPx, rimPaint);
            } else {
                canvas.restoreToCount(save);
                if ((borderColor >>> 24) > 0) {
                    float half = strokePx * 0.5f;
                    boundsF.inset(half, half);
                    canvas.drawRoundRect(boundsF, radiusPx, radiusPx, borderPaint);
                }
            }
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter cf) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    static GradientDrawable cardDrawable(Context ctx, int bgColor, int radiusDp) {
        int r = (radiusDp == 18) ? widgetRadiusDp : radiusDp;
        return cardDrawable(ctx, bgColor, effectiveCardBorder(), r);
    }

    static GradientDrawable cardDrawable(Context ctx, int bgColor, int borderColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(bgColor);
        int r = (radiusDp == 18) ? widgetRadiusDp : radiusDp;
        d.setCornerRadius(dp(ctx, r));
        int strokeW = (borderColor >>> 24) == 0 ? 0 : Math.max(1, dp(ctx, 1));
        d.setStroke(strokeW, borderColor);
        return d;
    }

    static GradientDrawable rounded(Context ctx, int bgColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(bgColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        return d;
    }

    /** Returns stroke width in px smoothly scaled by weightPct (0..100 -> 0.55x..1.65x). */
    static float iconStrokePx(Context ctx, float baseDp) {
        float mult = 0.55f + (weightPct / 100f) * 1.10f;
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, baseDp * mult,
                ctx.getResources().getDisplayMetrics());
    }

    /** Returns a Typeface smoothly matching weightPct (0..100 -> 200..850). */
    static Typeface font(boolean emphasis) {
        int base = 220 + Math.round((weightPct / 100f) * 530f); // 220..750
        int w = Math.max(100, Math.min(900, emphasis ? base + 120 : base));
        if (Build.VERSION.SDK_INT >= 28) {
            return Typeface.create(Typeface.SANS_SERIF, w, false);
        }
        return w >= 550 ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT;
    }

    static int dp(Context ctx, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics()));
    }

    /** Creates a wide, modern Flyme/iOS-style blue-filled pill slider replacing the stock Android SeekBar. */
    static SeekBar createSlider(Context ctx) {
        return new WideBlueSeekBar(ctx);
    }

    /** Creates a large, smooth iOS-style blue pill Switch replacing the stock green Android Switch. */
    static Switch createSwitch(Context ctx) {
        return new GeelyBlueSwitch(ctx);
    }

    private static final DecelerateInterpolator PRESS_DOWN_INTERP = new DecelerateInterpolator(1.6f);
    private static final OvershootInterpolator PRESS_UP_INTERP = new OvershootInterpolator(1.5f);

    /**
     * Attaches a smooth tactile scale-up animation on touch down and spring-back on release,
     * giving visual physical feedback on screens without a vibration motor.
     */
    static void attachPressScale(View v) {
        attachPressScale(v, 1.05f);
    }

    static void attachPressScale(View v, float upScale) {
        if (v == null) return;
        v.setOnTouchListener((view, ev) -> {
            if (!view.isClickable() || !view.isEnabled()) return false;
            int act = ev.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                // Allow the scaled button/widget to expand cleanly beyond its cell bounds without clipping
                android.view.ViewParent p = view.getParent();
                for (int depth = 0; depth < 3 && p instanceof android.view.ViewGroup; depth++) {
                    android.view.ViewGroup vg = (android.view.ViewGroup) p;
                    vg.setClipChildren(false);
                    vg.setClipToPadding(false);
                    p = vg.getParent();
                }
                view.animate().cancel();
                view.setTranslationZ(dp(view.getContext(), 6));
                view.animate().scaleX(upScale).scaleY(upScale)
                        .setDuration(110L).setInterpolator(PRESS_DOWN_INTERP).start();
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                view.animate().cancel();
                view.animate().scaleX(1f).scaleY(1f).translationZ(0f)
                        .setDuration(190L).setInterpolator(PRESS_UP_INTERP).start();
            }
            return false; // never consume click/long-press/drag events
        });
    }

    private static final class GeelyBlueSwitch extends Switch {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private float thumbPos = 0f; // 0 = OFF, 1 = ON
        private ValueAnimator anim;
        private final int pillW, pillH, inset;

        GeelyBlueSwitch(Context ctx) {
            super(ctx);
            this.pillW = dp(ctx, 64);
            this.pillH = dp(ctx, 36);
            this.inset = dp(ctx, 3);
            setThumbDrawable(null);
            setTrackDrawable(null);
            setBackground(null);
            setShowText(false);
            trackPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setStyle(Paint.Style.FILL);
            thumbPaint.setColor(Color.WHITE);
            shadowPaint.setStyle(Paint.Style.FILL);
            shadowPaint.setColor(0x28000000);
        }

        @Override public void setChecked(boolean checked) {
            boolean was = isChecked();
            super.setChecked(checked);
            float target = checked ? 1f : 0f;
            if (was == checked && !isAttachedToWindow()) {
                thumbPos = target;
                invalidate();
                return;
            }
            if (!isAttachedToWindow()) {
                thumbPos = target;
                invalidate();
                return;
            }
            if (anim != null) anim.cancel();
            anim = ValueAnimator.ofFloat(thumbPos, target);
            anim.setDuration(180L);
            anim.setInterpolator(PRESS_DOWN_INTERP);
            anim.addUpdateListener(a -> {
                thumbPos = (Float) a.getAnimatedValue();
                invalidate();
            });
            anim.start();
        }

        @Override public void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            CharSequence txt = getText();
            if (txt == null || txt.length() == 0) {
                int w = pillW + getPaddingLeft() + getPaddingRight();
                int h = pillH + getPaddingTop() + getPaddingBottom();
                setMeasuredDimension(View.resolveSize(w, widthMeasureSpec), View.resolveSize(h, heightMeasureSpec));
            } else {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                int minW = getMeasuredWidth() + pillW + dp(getContext(), 16);
                int minH = Math.max(getMeasuredHeight(), pillH + getPaddingTop() + getPaddingBottom());
                setMeasuredDimension(View.resolveSize(minW, widthMeasureSpec), View.resolveSize(minH, heightMeasureSpec));
            }
        }

        @Override protected void onDraw(Canvas canvas) {
            CharSequence txt = getText();
            if (txt != null && txt.length() > 0) {
                super.onDraw(canvas);
            }
            int w = getWidth();
            int h = getHeight();
            float right = w - getPaddingRight();
            float left = (txt != null && txt.length() > 0)
                    ? (right - pillW)
                    : ((w - pillW) * 0.5f);
            float top = (h - pillH) * 0.5f;
            trackRect.set(left, top, left + pillW, top + pillH);

            int offCol = dark ? 0xFF3E4756 : 0xFFA6B0BD;
            int onCol = 0xFF1A78F7; // crisp Geely blue-cyan
            trackPaint.setColor(blendColor(offCol, onCol, thumbPos));
            float r = pillH * 0.5f;
            canvas.drawRoundRect(trackRect, r, r, trackPaint);

            float thumbR = (pillH - inset * 2f) * 0.5f;
            float cxOff = left + inset + thumbR;
            float cxOn = left + pillW - inset - thumbR;
            float cx = cxOff + (cxOn - cxOff) * thumbPos;
            float cy = top + pillH * 0.5f;
            canvas.drawCircle(cx, cy + dp(getContext(), 1), thumbR, shadowPaint);
            canvas.drawCircle(cx, cy, thumbR, thumbPaint);
        }

        private static int blendColor(int c0, int c1, float t) {
            float cl = Math.max(0f, Math.min(1f, t));
            int a = Math.round(Color.alpha(c0) + (Color.alpha(c1) - Color.alpha(c0)) * cl);
            int r = Math.round(Color.red(c0) + (Color.red(c1) - Color.red(c0)) * cl);
            int g = Math.round(Color.green(c0) + (Color.green(c1) - Color.green(c0)) * cl);
            int b = Math.round(Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * cl);
            return Color.argb(a, r, g, b);
        }
    }

    private static final class WideBlueSeekBar extends SeekBar {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint gripPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final RectF fillRect = new RectF();
        private final RectF gripRect = new RectF();
        private final Path clipPath = new Path();
        private int lastShaderW = -1;

        WideBlueSeekBar(Context ctx) {
            super(ctx);
            setThumb(null);
            setProgressDrawable(null);
            setBackground(null);
            setSplitTrack(false);
            setPadding(0, 0, 0, 0);
            int minH = dp(ctx, 42);
            setMinimumHeight(minH);
            trackPaint.setStyle(Paint.Style.FILL);
            borderPaint.setStyle(Paint.Style.STROKE);
            borderPaint.setStrokeWidth(Math.max(1f, dp(ctx, 1)));
            fillPaint.setStyle(Paint.Style.FILL);
            gripPaint.setStyle(Paint.Style.FILL);
        }

        @Override
        protected synchronized void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int wantH = dp(getContext(), 44);
            int w = View.resolveSize(dp(getContext(), 280), widthMeasureSpec);
            int h = View.resolveSize(wantH, heightMeasureSpec);
            setMeasuredDimension(w, Math.max(dp(getContext(), 38), h));
        }

        @Override
        protected synchronized void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;

            float barH = Math.min(h - dp(getContext(), 6), dp(getContext(), 34));
            float top = (h - barH) * 0.5f;
            float rad = dp(getContext(), 12);
            trackRect.set(0, top, w, top + barH);

            trackPaint.setColor(dark ? 0x26FFFFFF : 0xFFDCE6F4);
            borderPaint.setColor(dark ? 0x24FFFFFF : 0x281366F5);

            if (lastShaderW != w) {
                lastShaderW = w;
                fillPaint.setShader(new LinearGradient(
                        0f, 0f, w, 0f,
                        new int[]{ 0xFF1366F5, 0xFF2B8CFA, 0xFF38BDF8 },
                        null,
                        Shader.TileMode.CLAMP));
            }

            int max = Math.max(1, getMax());
            float frac = Math.max(0f, Math.min(1f, (float) getProgress() / (float) max));
            float fillW = frac * w;

            int save = canvas.save();
            clipPath.reset();
            clipPath.addRoundRect(trackRect, rad, rad, Path.Direction.CW);
            canvas.clipPath(clipPath);

            // Track background
            canvas.drawRect(trackRect, trackPaint);

            // Active blue fill
            if (fillW > 0.5f) {
                fillRect.set(0, top, fillW, top + barH);
                canvas.drawRect(fillRect, fillPaint);
            }

            // Crisp vertical pill grip near the active edge
            float gripW = dp(getContext(), 5);
            float gripH = barH * 0.52f;
            float margin = dp(getContext(), 9);
            float gripCx = Math.max(margin, Math.min(w - margin, fillW - dp(getContext(), 7)));
            float gripTop = top + (barH - gripH) * 0.5f;
            gripRect.set(gripCx - gripW * 0.5f, gripTop, gripCx + gripW * 0.5f, gripTop + gripH);
            gripPaint.setColor(fillW > dp(getContext(), 14) ? 0xF2FFFFFF : (dark ? 0xAAFFFFFF : 0xAA1366F5));
            canvas.drawRoundRect(gripRect, gripW * 0.5f, gripW * 0.5f, gripPaint);

            canvas.restoreToCount(save);

            // Subtle outer rim
            float halfStroke = borderPaint.getStrokeWidth() * 0.5f;
            trackRect.inset(halfStroke, halfStroke);
            canvas.drawRoundRect(trackRect, rad, rad, borderPaint);
        }
    }
}
