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
 *   t_x, t_y, t_sp       outside temperature: distance from the left and top edge, text size
 *   b_r, b_y, b_sp       battery: distance from the RIGHT edge (to the left of the stock icons), from the top, size
 *   h_x, h_y             cabin number box: from the left and top edge (it covers the stock sticks)
 *   h_w, h_h             cabin number box size (0 = fit the text)
 *   h_sp, h_bg, h_fg     cabin number: text size, background and text colour (0xAARRGGBB)
 *   gate_fan             1: show the number only while the fan runs (so the stock OFF stays visible)
 *   hvac_area_l/r        seat areas whose setpoints are read (1 driver, 4 passenger)
 * "reset" restores the defaults.
 */
final class OverlayConfig {
    private static final String[] KEYS = {
            "top_on", "hvac_on", "t_x", "t_y", "t_sp", "b_r", "b_y", "b_sp",
            "h_x", "h_y", "h_w", "h_h", "h_sp", "h_bg", "h_fg", "gate_fan",
            "hvac_area_l", "hvac_area_r"};
    // Measured on the 1920x1080 screen: the stock sticks are x 1015..1136, y 1014..1037, the arrows
    // x 971..986 and 1165..1180, the bar colour is (240,245,250) and the text colour (24,25,26).
    private static final int[] DEFAULTS = {
            1, 1, 40, 17, 24, 340, 22, 24,
            996, 1000, 154, 48, 38, 0xFFF0F5FA, 0xFF18191A, 1,
            1, 4};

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
            boolean colour = "h_bg".equals(kv[0]) || "h_fg".equals(kv[0]);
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