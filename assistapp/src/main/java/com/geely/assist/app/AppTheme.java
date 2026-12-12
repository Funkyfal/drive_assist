package com.geely.assist.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.util.TypedValue;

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

    static volatile String mode = "auto";
    static volatile boolean carDark = true;
    static volatile boolean dark = true;
    static volatile boolean wallpaperActive = false;
    static volatile int weightPct = 45;
    static volatile boolean showTileLabels = false;
    static volatile boolean showClockSeconds = true;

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

    static void load(SharedPreferences prefs) {
        mode = prefs.getString(KEY_THEME_MODE, "auto");
        weightPct = Math.max(0, Math.min(100, prefs.getInt(KEY_WEIGHT_PCT, 45)));
        showTileLabels = prefs.getBoolean(KEY_TILE_LABELS, false);
        showClockSeconds = prefs.getBoolean(KEY_CLOCK_SECS, true);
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

    static void resolve() {
        if ("light".equals(mode)) dark = false;
        else if ("dark".equals(mode)) dark = true;
        else dark = carDark;

        if (dark) applyDarkPalette();
        else applyLightPalette();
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
        muted = 0xFF98989F;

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
        // Light glass style: airy sky-blue gradient background, frosted transparent cards,
        // subtle border, crisp white text on widgets, soft sky-blue accent.
        bg = 0xFF6B8DA6;              // soft slate-blue base when no photo wallpaper is set
        card = 0x38FFFFFF;            // translucent frosted glass
        cardGlass = 0x34FFFFFF;
        cardBorder = 0x66FFFFFF;      // crisp light glass outline
        subcard = 0x2E0F1F2E;
        button = 0x44FFFFFF;
        accent = 0xFF38BDF8;          // light sky blue
        accentFg = Color.WHITE;
        accentSoftBg = 0x4038BDF8;
        text = 0xFFFFFFFF;            // white text on glass widgets
        muted = 0xD4FFFFFF;

        // Flyme Auto light settings (matching Geely settings.png)
        settingsBg = 0xFFDFE4EC;
        settingsPanel = 0xFFFFFFFF;
        settingsRow = 0xFFFFFFFF;
        settingsText = 0xFF1B2028;
        settingsMuted = 0xFF6B7380;
        settingsDivider = 0x18000000;
        settingsGoodBg = 0xFFDDF5E6;
        settingsGoodText = 0xFF15803D;

        good = 0xFF4ADE80;
        goodBg = 0x4D0C2618;
        cool = 0xFF7DD3FC;
        coolBg = 0x4D0D2538;
        warm = 0xFFFF9F0A;
        heatActiveBg = 0x5E0E1318;    // subtly darkened glass when heat is ON
        heatActiveBorder = 0xAAFF9F0A;
        bad = 0xFFFF5A52;
        badBg = 0x38FF5A52;
    }

    static int cardSurface() {
        return wallpaperActive ? cardGlass : card;
    }

    static GradientDrawable cardDrawable(Context ctx, int bgColor, int radiusDp) {
        return cardDrawable(ctx, bgColor, cardBorder, radiusDp);
    }

    static GradientDrawable cardDrawable(Context ctx, int bgColor, int borderColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(bgColor);
        d.setCornerRadius(dp(ctx, radiusDp));
        d.setStroke(Math.max(1, dp(ctx, 1)), borderColor);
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
}
