package com.geely.modehelper;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/**
 * The apps' door into the helper, as method calls (no tables):
 *   seat_get                                settings and live readings of the seat heating
 *   seat_set    arg=drv|psg, extras enabled(boolean), level(int 1..3), adaptive(boolean),
 *               a1(int 1..30), a2(int 1..30) minutes of the first two adaptive stages
 *   seat_apply  arg=drv|psg, extra level(int 0..3)     write a level right now (a test)
 *   status                                  outside temperature, battery, gear, cabin setpoints, overlay settings
 *   overlay_set arg="key=value:key=value" or "reset"    see OverlayConfig
 * From adb the extras may not arrive, so short forms in arg work too:
 *   seat_set    --arg drv:off | drv:on | psg:on:2 | drv:adaptive:a1=1:a2=1 | drv:const
 *   seat_apply  --arg psg:1
 *   adb shell content call --uri content://com.geely.modehelper.settings --method seat_get
 * Guarded by the signature permission in the manifest.
 */
public class SettingsProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    private static Integer number(String s) {
        try { return Integer.parseInt(s); }
        catch (NumberFormatException e) { return null; }
    }

    private static Bundle status(Context ctx) {
        OverlayConfig cfg = OverlayConfig.of(ctx);
        Bundle b = CarStatus.get(ctx).read(cfg.get("hvac_area_l"), cfg.get("hvac_area_r"));
        cfg.put(b);
        return b;
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        if (ctx == null || method == null) return null;
        try {
            if ("status".equals(method)) {
                return status(ctx);
            }
            if ("overlay_set".equals(method)) {
                String result = OverlayConfig.of(ctx).set(arg);
                Log.i(CarMode.TAG, "overlay: " + result);
                Bundle b = status(ctx);
                b.putString("overlay_result", result);
                return b;
            }
            SeatHeatAutomation a = SeatHeatAutomation.start(ctx);
            if ("seat_set".equals(method)) {
                String seat = arg;
                Boolean enabled = null, adaptive = null;
                Integer level = null, a1 = null, a2 = null;
                if (extras != null) {
                    if (extras.containsKey("enabled")) enabled = extras.getBoolean("enabled");
                    if (extras.containsKey("adaptive")) adaptive = extras.getBoolean("adaptive");
                    if (extras.containsKey("level")) level = extras.getInt("level");
                    if (extras.containsKey("a1")) a1 = extras.getInt("a1");
                    if (extras.containsKey("a2")) a2 = extras.getInt("a2");
                }
                if (arg != null && arg.contains(":")) {
                    String[] t = arg.split(":");
                    seat = t[0];
                    for (int i = 1; i < t.length; i++) {
                        String x = t[i];
                        if ("on".equals(x)) enabled = true;
                        else if ("off".equals(x)) enabled = false;
                        else if ("adaptive".equals(x)) adaptive = true;
                        else if ("const".equals(x)) adaptive = false;
                        else if (x.startsWith("a1=")) a1 = number(x.substring(3));
                        else if (x.startsWith("a2=")) a2 = number(x.substring(3));
                        else level = number(x);
                    }
                }
                a.set(seat, enabled, level, adaptive, a1, a2);
            } else if ("seat_apply".equals(method)) {
                String seat = arg;
                int level = extras != null ? extras.getInt("level", -1) : -1;
                if (arg != null && arg.contains(":")) {
                    String[] t = arg.split(":");
                    seat = t[0];
                    Integer n = number(t[1]);
                    level = n == null ? -1 : n;
                }
                boolean ok = a.applyNow(seat, level);
                Bundle r = a.snapshot();
                r.putBoolean("apply_ok", ok);
                return r;
            }
            return a.snapshot();
        } catch (RuntimeException e) {
            Log.w(CarMode.TAG, "settings: " + e);
            return null;
        }
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}