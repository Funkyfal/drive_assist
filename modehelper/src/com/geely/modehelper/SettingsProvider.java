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
 *   seat_get                               settings and live readings
 *   seat_set  arg=drv|psg  extras enabled(boolean), level(int 1..3)
 *   seat_apply arg=drv|psg extras level(int 0..3)    write a level right now (a test)
 * Guarded by the signature permission in the manifest. From adb:
 *   adb shell content call --uri content://com.geely.modehelper.settings --method seat_get
 */
public class SettingsProvider extends ContentProvider {
    @Override public boolean onCreate() { return true; }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        if (ctx == null || method == null) return null;
        SeatHeatAutomation a = SeatHeatAutomation.start(ctx);
        try {
            if ("seat_set".equals(method) && extras != null) {
                Boolean enabled = extras.containsKey("enabled") ? extras.getBoolean("enabled") : null;
                Integer level = extras.containsKey("level") ? extras.getInt("level") : null;
                a.set(arg, enabled, level);
            } else if ("seat_apply".equals(method) && extras != null) {
                boolean ok = a.applyNow(arg, extras.getInt("level", -1));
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