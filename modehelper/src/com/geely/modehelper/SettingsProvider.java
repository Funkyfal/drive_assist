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
 *   status                                  outside temperature, battery, gear, cabin setpoints, overlay settings, Wi-Fi & theme
 *   overlay_set arg="key=value:key=value" or "reset"    see OverlayConfig
 *   wifi_list                               Wi-Fi status and visible/saved networks
 *   wifi_toggle arg="on|off" or extra enabled(boolean)
 *   wifi_scan                               triggers Wi-Fi scan and returns wifi_list
 *   wifi_connect arg=ssid, extras password, net_id, caps
 *   wifi_forget  arg=ssid, extra net_id
 *   hvac_toggle arg=power|ac|defrost (or power:1), extra on(boolean)
 *   wheel_heat  arg=0|1|2, extra level(int)
 *   carplay_wireless arg=on|off, extra enabled(boolean)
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
            if ("wifi_list".equals(method)) {
                return WifiControl.list(ctx);
            }
            if ("wifi_toggle".equals(method)) {
                boolean enabled = extras != null && extras.containsKey("enabled")
                        ? extras.getBoolean("enabled")
                        : "on".equalsIgnoreCase(arg);
                return WifiControl.setEnabled(ctx, enabled);
            }
            if ("wifi_scan".equals(method)) {
                return WifiControl.scan(ctx);
            }
            if ("wifi_connect".equals(method)) {
                String ssid = extras != null && extras.containsKey("ssid") ? extras.getString("ssid") : arg;
                String pw = extras != null ? extras.getString("password") : null;
                int netId = extras != null ? extras.getInt("net_id", -1) : -1;
                String caps = extras != null ? extras.getString("caps") : "";
                return WifiControl.connect(ctx, ssid, pw, netId, caps);
            }
            if ("wifi_forget".equals(method)) {
                int netId = extras != null ? extras.getInt("net_id", -1) : -1;
                return WifiControl.forget(ctx, netId, arg);
            }
            if ("hvac_toggle".equals(method)) {
                String which = arg;
                boolean on = extras != null && extras.getBoolean("on", false);
                if (arg != null && arg.contains(":")) {
                    String[] t = arg.split(":", 2);
                    which = t[0];
                    on = "1".equals(t[1]) || "on".equalsIgnoreCase(t[1]) || "true".equalsIgnoreCase(t[1]);
                }
                boolean ok = CarStatus.get(ctx).writeHvacFlag(which, on);
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("wheel_heat".equals(method)) {
                Integer n = arg != null ? number(arg.trim()) : null;
                int level = extras != null && extras.containsKey("level")
                        ? extras.getInt("level")
                        : (n != null ? n : 0);
                boolean ok = CarStatus.get(ctx).writeWheelHeat(level);
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("carplay_wireless".equals(method)) {
                String res;
                String low = arg == null ? "" : arg.toLowerCase(java.util.Locale.ENGLISH);
                if ("connect".equals(low) || low.startsWith("connect:")) {
                    String mac = arg.contains(":") ? arg.substring(arg.indexOf(':') + 1) : null;
                    res = WirelessCarplay.connectNow(ctx, mac);
                } else if ("target".equals(low) || low.startsWith("target:")) {
                    String mac = arg.contains(":") ? arg.substring(arg.indexOf(':') + 1) : "";
                    res = WirelessCarplay.setTargetMac(ctx, mac);
                } else {
                    boolean enable = extras != null && extras.containsKey("enabled")
                            ? extras.getBoolean("enabled")
                            : "on".equalsIgnoreCase(arg) || "1".equals(arg) || "true".equalsIgnoreCase(arg);
                    res = WirelessCarplay.setEnabled(ctx, enable);
                }
                Bundle b = status(ctx);
                b.putString("cp_wireless_result", res);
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