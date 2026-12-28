package com.geely.modehelper;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

/**
 * Where and how the overlay is drawn. All sizes are pixels on the 1920x1080
 * screen, changeable from adb without rebuilding:
 *   adb shell content call --uri content://com.geely.modehelper.settings \
 *     --method overlay_set --arg t_x=40:t_y=17
 * Keys:
 *   top_on, hvac_on      1/0: the top elements (outside temperature, battery) and the cabin number
 *   w_on, w_native       1/0: clickable Wi-Fi icon in top bar; 1 = Android WIFI_SETTINGS, 0 = assistapp WifiActivity
 *   t_x, t_y, t_sp       outside temperature: left offset (108 clears left BT/CarPlay shield), top, text size
 *   b_r, b_r_media       battery: right offset normally, and right offset when StatusBar media pill is active (0 = no shift)
 *   b_y, b_sp, b_icon    battery: top offset, % text size, icon height (0 = match b_sp)
 *   w_r, w_y, w_sp, w_gap Wi-Fi icon: manual RIGHT offset (0 = auto-align left of battery), top, size, gap to battery
 *   h_x, h_y             cabin number box: from the left and top edge (it covers the stock sticks)
 *   h_w, h_h             cabin number box size (0 = fit the text)
 *   h_sp, h_bg, h_fg     cabin number (light theme): text size, background and text colour (0xAARRGGBB)
 *   h_bg_dark, h_fg_dark cabin number (dark theme): background and text colour (0xAARRGGBB)
 *   dark_mode            0 = auto (Configuration.uiMode), 1 = force light, 2 = force dark
 *   cp_mode              0 = auto (CarPlay in foreground), 1 = force normal, 2 = force CarPlay
 *   cp_x, cp_dock_w      CarPlay left dock X offset and column width
 *   cp_top_y, cp_gap     CarPlay start Y (below 3G icon) and vertical spacing between temp, battery, Wi-Fi
 *   cp_t_sp              CarPlay outside temperature text size
 *   cp_b_icon, cp_b_sp, cp_b_gap  CarPlay battery icon height, % text size (under icon), gap between icon and %
 *   cp_w_sp              CarPlay Wi-Fi icon height
 *   gate_fan             1: show the number only while the fan runs (so the stock OFF stays visible)
 *   hvac_area_l/r        seat areas whose setpoints are read (1 driver, 4 passenger)
 *   door_lock_inv        0: 1=locked/0=unlocked on 0x264020aa; 1: inverted (0=locked/1=unlocked)
 * "reset" restores the defaults.
 */
final class OverlayConfig {
    private static final String[] KEYS = {
            "top_on", "hvac_on", "w_on", "w_native",
            "t_x", "t_y", "t_sp",
            "b_r", "b_r_media", "b_y", "b_sp", "b_icon",
            "w_r", "w_y", "w_sp", "w_gap",
            "h_x", "h_y", "h_w", "h_h", "h_sp", "h_bg", "h_fg",
            "h_bg_dark", "h_fg_dark", "dark_mode",
            "cp_mode", "cp_x", "cp_dock_w", "cp_top_y", "cp_gap",
            "cp_t_sp", "cp_b_icon", "cp_b_sp", "cp_b_gap", "cp_w_sp",
            "gate_fan", "hvac_area_l", "hvac_area_r", "door_lock_inv",
            "spd_on", "spd_kmh", "spd_cd", "spd_snd",
            "avas_on", "avas_max_kmh", "avas_vol", "lock_snd_on", "lock_vol",
            "top_center", "door_pause_audio", "top_order", "batt_pct_mode", "debug_cap", "block_auto_fheat", "auto_wifi"};
    // Measured on the 1920x1080 screen: light bar (240,245,250), dark bar (18,21,26) = 0xFF12151A.
    // Left CarPlay/BT shield icon spans x 36..80; media pill starts around x 1430 (490 from right).
    // CarPlay left dock spans x 12..112 (center 62) with free space y 110..312 below 3G.
    private static final int[] DEFAULTS = {
            1, 1, 1, 1,
            108, 21, 26,
            430, 430, 22, 24, 0,
            0, 13, 26, 4,
            996, 1000, 154, 48, 38, 0xFFF0F5FA, 0xFF18191A,
            0xFF12151A, 0xFFF2F4F6, 0,
            0, 14, 96, 114, 14,
            28, 30, 24, 3, 30,
            1, 1, 4, 0,
            0, 70, 12, 2,
            0, 30, 80, 0, 90,
            1, 0, 123, 0, 0, 0, 0};

    private static OverlayConfig instance;

    static synchronized OverlayConfig of(Context ctx) {
        if (instance == null) instance = new OverlayConfig(ctx.getApplicationContext());
        return instance;
    }

    private final SharedPreferences prefs;

    private OverlayConfig(Context app) {
        this.prefs = app.getSharedPreferences("overlay", Context.MODE_PRIVATE);
    }

    private static int indexOf(String key) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) return i;
        return -1;
    }

    int get(String key) {
        int i = indexOf(key);
        if (i < 0) return 0;
        return prefs.getInt(key, DEFAULTS[i]);
    }

    /** Applies "key=value:key=value" (decimal or 0x hex values); returns what happened. */
    synchronized String set(String spec) {
        if (spec == null || spec.isEmpty()) return "nothing to set";
        if ("reset".equals(spec)) {
            prefs.edit().clear().apply();
            return "reset to defaults";
        }
        SharedPreferences.Editor e = prefs.edit();
        StringBuilder done = new StringBuilder();
        for (String part : spec.split(":")) {
            String[] kv = part.split("=", 2);
            if (kv.length != 2 || indexOf(kv[0]) < 0) return "refused: unknown or malformed '" + part + "'";
            long v;
            try {
                v = Long.decode(kv[1]);
            } catch (NumberFormatException ex) {
                return "refused: '" + part + "' is not a number";
            }
            boolean colour = "h_bg".equals(kv[0]) || "h_fg".equals(kv[0])
                    || "h_bg_dark".equals(kv[0]) || "h_fg_dark".equals(kv[0]);
            if (!colour && (v < -5000 || v > 5000)) return "refused: '" + part + "' is out of range";
            e.putInt(kv[0], (int) v);
            done.append(part).append(' ');
        }
        e.apply();
        return "set " + done.toString().trim();
    }

    /** Adds every value to the bundle as "cfg_<key>". */
    void put(Bundle b) {
        for (String k : KEYS) b.putInt("cfg_" + k, get(k));
    }
}