package com.geely.assist.core;

import java.util.Locale;

/**
 * Text and numbers for the status overlay. Plain Java, tested on a desktop JVM.
 */
public final class StatusFormat {
    /** Below this rounded percentage the battery is drawn red. */
    public static final int LOW_SOC_PERCENT = 20;
    /** CURRENT_GEAR value for reverse. */
    public static final int GEAR_REVERSE = 2;
    /** Package names used by Apple CarPlay / smartphone projection on the head unit. */
    public static final String CARPLAY_PACKAGE = "com.njda.adapter";
    public static final String CARPLAY_ALT_PACKAGE = "com.njda.carplay";

    private StatusFormat() { }

    /** True when the foreground package is Apple CarPlay. */
    public static boolean isCarPlayPackage(String pkg) {
        return CARPLAY_PACKAGE.equals(pkg) || CARPLAY_ALT_PACKAGE.equals(pkg);
    }

    /** Picks dark or light colour based on active theme. */
    public static int themeColor(boolean dark, int lightColor, int darkColor) {
        return dark ? darkColor : lightColor;
    }

    /** Outside temperature in degrees C from the car's raw value, (raw - 80) / 2; null if unreadable or absurd. */
    public static Float outsideCelsius(Integer raw) {
        if (raw == null) return null;
        float c = (raw - 80) / 2.0f;
        return (c < -60f || c > 90f) ? null : c;
    }

    /** "5°C", "-3.5°C", or "22°" without the unit; the nearest half degree; "--" when unknown. */
    public static String temperatureText(Float celsius, boolean withUnit) {
        if (celsius == null || celsius.isNaN() || celsius.isInfinite()) return "--";
        String unit = withUnit ? "°C" : "°";
        float rounded = Math.round(celsius * 2) / 2.0f;
        if (rounded == Math.rint(rounded)) return String.format(Locale.US, "%d%s", (int) rounded, unit);
        return String.format(Locale.US, "%.1f%s", rounded, unit);
    }

    /** The shown percentage, 0..100, or -1 when unknown. */
    public static int roundedPercent(Float soc) {
        if (soc == null || soc.isNaN() || soc.isInfinite()) return -1;
        return Math.max(0, Math.min(100, Math.round(soc)));
    }

    /** "77%", or "--%" when unknown. */
    public static String percentText(Float soc) {
        int p = roundedPercent(soc);
        return p < 0 ? "--%" : p + "%";
    }

    /** True when the shown percentage is under LOW_SOC_PERCENT. */
    public static boolean isLow(Float soc) {
        int p = roundedPercent(soc);
        return p >= 0 && p < LOW_SOC_PERCENT;
    }

    /** How full the battery is drawn, 0..1. */
    public static float fill(Float soc) {
        int p = roundedPercent(soc);
        return p < 0 ? 0f : p / 100f;
    }

    /**
     * Whether the cabin temperature number is drawn over the stock sticks.
     * The stock bar shows the word OFF instead of the sticks while the climate
     * is off (fan speed 0), and that word must stay visible. Never in reverse.
     *
     * @param gateFan  true: draw only while the fan runs (fan above 0); false: always draw
     * @param fan      fan speed, -1 when unreadable (counts as off when gating)
     * @param setpoint the setpoint in degrees C, null when unreadable
     */
    public static boolean cabinNumberVisible(boolean gateFan, int fan, Float setpoint, int gear) {
        if (setpoint == null || setpoint.isNaN() || setpoint.isInfinite()) return false;
        if (gear == GEAR_REVERSE) return false;
        return !gateFan || fan > 0;
    }
}