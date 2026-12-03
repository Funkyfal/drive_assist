package com.geely.modehelper;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;

/**
 * Where and how the overlay is drawn. All numbers are pixels on the 1920x1080
 * screen, changeable from adb without rebuilding:
 *   adb shell content call --uri content://com.geely.modehelper.settings \
 *     --method overlay_set --arg t_x=40:t_y=12
 * Keys:
 *   top_on, hvac_on     1/0: the top elements (outside temperature, battery) and the bottom numbers
 *   t_x, t_y, t_sp      outside temperature: distance from the left and top edge, text size
 *   b_r, b_y, b_sp      battery: distance from the RIGHT edge (to the left of the stock icons), from the top, size
 *   h_sp, h_bg          bottom numbers: text size, background colour (0xAARRGGBB, 0 = none)
 *   h_w, h_h            bottom numbers: fixed box size (0 = fit the text)
 *   hl_x, hl_y          left number: from the left and top edge
 *   hr_x, hr_y          right number: from the left and top edge
 *   hvac_area_l/r       areas of the left and right setpoint
 * "reset" restores the defaults.
 */
final class OverlayConfig {
    private static final String[] KEYS = {
            "top_on", "hvac_on", "t_x", "t_y", "t_sp", "b_r", "b_y", "b_sp",
            "h_sp", "h_bg", "h_w", "h_h", "hl_x", "hl_y", "hr_x", "hr_y",
            "hvac_area_l", "hvac_area_r"};
    private static final int[] DEFAULTS = {
            1, 0, 24, 8, 30, 440, 8, 28,
            44, 0, 0, 0, 300, 990, 1500, 990,
            49, 68};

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
            if (!"h_bg".equals(kv[0]) && (v < -5000 || v > 5000)) return "refused: '" + part + "' is out of range";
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