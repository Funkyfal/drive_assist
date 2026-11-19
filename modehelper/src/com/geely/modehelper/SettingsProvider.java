package com.geely.modehelper;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

/**
 * The app's door into the helper, as method calls (no tables):
 *   seat_get                                settings and live readings
 *   seat_set    arg=drv|psg, extras enabled(boolean), level(int 1..3)
 *   seat_apply  arg=drv|psg, extra level(int 0..3)     write a level right now (a test)
 * From adb the extras may not arrive, so short forms in arg work too:
 *   seat_set    --arg drv:off | drv:on | psg:on:2 | psg:3
 *   seat_apply  --arg psg:1
 *   adb shell content call --uri content://com.geely.modehelper.settings --method seat_get
 * Guarded by the signature permission in the manifest.
 */
public class SettingsProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        if (ctx == null || method == null) return null;
        SeatHeatAutomation a = SeatHeatAutomation.start(ctx);
        try {
            if ("seat_set".equals(method)) {
                String seat = arg;
                Boolean enabled = null;
                Integer level = null;
                if (extras != null) {
                    if (extras.containsKey("enabled")) enabled = extras.getBoolean("enabled");
                    if (extras.containsKey("level")) level = extras.getInt("level");
                }
                if (arg != null && arg.contains(":")) {
                    String[] t = arg.split(":");
                    seat = t[0];
                    for (int i = 1; i < t.length; i++) {
                        if ("on".equals(t[i])) enabled = true;
                        else if ("off".equals(t[i])) enabled = false;
                        else {
                            try { level = Integer.parseInt(t[i]); }
                            catch (NumberFormatException ignored) { }
                        }
                    }
                }
                a.set(seat, enabled, level);
            } else if ("seat_apply".equals(method)) {
                String seat = arg;
                int level = extras != null ? extras.getInt("level", -1) : -1;
                if (arg != null && arg.contains(":")) {
                    String[] t = arg.split(":");
                    seat = t[0];
                    try { level = Integer.parseInt(t[1]); }
                    catch (NumberFormatException e) { level = -1; }
                }
                boolean ok = a.applyNow(seat, level);
                Bundle r = a.snapshot();
                r.putBoolean("apply_ok", ok);
                return r;
            }
        } catch (RuntimeException e) {
            Log.w(CarMode.TAG, "settings: " + e);
        }
        return a.snapshot();
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}