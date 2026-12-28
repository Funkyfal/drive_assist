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
    private static volatile boolean overlayEnsured = false;

    @Override public boolean onCreate() { return true; }

    private static void ensureOverlayRunning(Context ctx) {
        if (StealthMode.isActive(ctx)) return;
        if (overlayEnsured) return;
        overlayEnsured = true;
        try {
            android.content.Intent si = new android.content.Intent(ctx, OverlayService.class);
            ctx.startForegroundService(si);
        } catch (Throwable t) {
            try { ctx.startService(new android.content.Intent(ctx, OverlayService.class)); } catch (Throwable ignored) { }
        }
    }

    private static Integer number(String s) {
        try { return Integer.parseInt(s); }
        catch (NumberFormatException e) { return null; }
    }

    private static volatile long lastManualFrontHeatOnMs = 0L;

    private static Bundle status(Context ctx) {
        OverlayConfig cfg = OverlayConfig.of(ctx);
        Bundle b = CarStatus.get(ctx).read(cfg.get("hvac_area_l"), cfg.get("hvac_area_r"));
        cfg.put(b);
        b.putLong("manual_fheat_ms", lastManualFrontHeatOnMs);
        b.putBoolean("adb_enabled", AdbControl.isEnabled(ctx));
        java.io.File customSnd = new java.io.File(ctx.getFilesDir(), "speed_alert_custom.audio");
        android.content.SharedPreferences sp = ctx.getSharedPreferences("overlay", Context.MODE_PRIVATE);
        b.putBoolean("spd_snd_custom", customSnd.isFile() && customSnd.length() > 0);
        b.putString("spd_snd_name", sp.getString("spd_snd_name", ""));
        java.io.File avasSnd = new java.io.File(ctx.getFilesDir(), "avas_custom.audio");
        b.putBoolean("avas_snd_custom", avasSnd.isFile() && avasSnd.length() > 0);
        b.putString("avas_snd_name", sp.getString("avas_snd_name", ""));
        java.io.File lockSnd = new java.io.File(ctx.getFilesDir(), "lock_custom.audio");
        b.putBoolean("lock_snd_custom", lockSnd.isFile() && lockSnd.length() > 0);
        b.putString("lock_snd_name", sp.getString("lock_snd_name", ""));
        return b;
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context ctx = getContext();
        if (ctx == null || method == null) return null;
        try {
            if ("status".equals(method)) {
                ensureOverlayRunning(ctx);
                return status(ctx);
            }
            if ("adb_set".equals(method)) {
                boolean enabled = extras != null && extras.containsKey("enabled")
                        ? extras.getBoolean("enabled")
                        : ("1".equals(arg) || "on".equalsIgnoreCase(arg) || "true".equalsIgnoreCase(arg));
                ctx.getSharedPreferences("overlay", Context.MODE_PRIVATE)
                        .edit().putBoolean("adb_want_on", enabled).commit();
                AdbControl.setIndefinite(ctx, enabled);
                return status(ctx);
            }
            if ("overlay_set".equals(method)) {
                String result = OverlayConfig.of(ctx).set(arg);
                Log.i(CarMode.TAG, "overlay: " + result);
                // Ensure OverlayService is running if speed alert, AVAS, or lock sound was toggled
                if (arg != null && (arg.contains("spd_on=1") || arg.contains("avas_on=1") || arg.contains("lock_snd_on=1"))) {
                    android.content.Intent si = new android.content.Intent(ctx, OverlayService.class);
                    try { ctx.startForegroundService(si); } catch (Throwable t) {
                        try { ctx.startService(si); } catch (Throwable ignored) { }
                    }
                }
                // Sync stock AVAS mute/restore when custom AVAS is toggled
                if (arg != null && (arg.contains("avas_on=1") || arg.contains("avas_on=0"))) {
                    boolean customAvasOn = OverlayConfig.of(ctx).get("avas_on") == 1;
                    java.io.File af = new java.io.File(ctx.getFilesDir(), "avas_custom.audio");
                    setStockAvasModeAsync(ctx, (customAvasOn && af.isFile() && af.length() > 0) ? 0 : 1);
                }
                Bundle b = status(ctx);
                b.putString("overlay_result", result);
                return b;
            }
            if ("wifi_list".equals(method)) {
                return WifiControl.list(ctx);
            }
            if ("wifi_toggle".equals(method) || "wifi_set".equals(method)) {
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
                boolean ok;
                if (on && HeatProgramRunner.isKnownKey(which) && HeatProgramRunner.startIfEnabled(ctx, which)) {
                    ok = true;
                } else {
                    if (!on && HeatProgramRunner.isKnownKey(which)) HeatProgramRunner.cancel(which);
                    ok = CarStatus.get(ctx).writeHvacFlag(which, on);
                }
                if ("front_heat".equals(which)) {
                    lastManualFrontHeatOnMs = on ? System.currentTimeMillis() : 0L;
                }
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("wheel_heat".equals(method)) {
                Integer n = arg != null ? number(arg.trim()) : null;
                int level = extras != null && extras.containsKey("level")
                        ? extras.getInt("level")
                        : (n != null ? n : 0);
                boolean ok;
                if (level > 0 && HeatProgramRunner.startIfEnabled(ctx, "wheel_heat")) {
                    ok = true;
                } else {
                    if (level <= 0) HeatProgramRunner.cancel("wheel_heat");
                    ok = CarStatus.get(ctx).writeWheelHeat(level);
                }
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("drive_mode".equals(method)) {
                Integer n = arg != null ? number(arg.trim()) : null;
                int mode = extras != null && extras.containsKey("mode")
                        ? extras.getInt("mode")
                        : (n != null ? n : -1);
                boolean ok = CarStatus.get(ctx).writeDriveMode(mode);
                int rawDrive = mode == 0 ? CarMode.DRIVE_ECO
                        : (mode == 1 ? CarMode.DRIVE_COMFORT : (mode == 2 ? CarMode.DRIVE_SPORT : -1));
                if (rawDrive > 0) ModeMemory.start(ctx).setDrive(rawDrive);
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("regen_mode".equals(method)) {
                Integer n = arg != null ? number(arg.trim()) : null;
                int level = extras != null && extras.containsKey("level")
                        ? extras.getInt("level")
                        : (n != null ? n : -1);
                boolean ok = CarStatus.get(ctx).writeRegenMode(level);
                int rawRegen = level == 0 ? CarMode.REGEN_LOW
                        : (level == 1 ? CarMode.REGEN_MID : (level == 2 ? CarMode.REGEN_HIGH : -1));
                if (rawRegen > 0) ModeMemory.start(ctx).setRegen(rawRegen);
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("fan_dir".equals(method)) {
                Integer n = arg != null ? number(arg.trim()) : null;
                int mask = extras != null && extras.containsKey("mask")
                        ? extras.getInt("mask")
                        : (n != null ? n : -1);
                boolean ok = CarStatus.get(ctx).writeFanDirection(mask);
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("hvac_temp".equals(method)) {
                float temp = extras != null && extras.containsKey("temp")
                        ? extras.getFloat("temp")
                        : (arg != null && number(arg.trim()) != null ? number(arg.trim()) : 22f);
                boolean ok = CarStatus.get(ctx).writeHvacTemp(temp);
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("hvac_fan".equals(method)) {
                Integer n = arg != null ? number(arg.trim()) : null;
                int spd = extras != null && extras.containsKey("speed")
                        ? extras.getInt("speed")
                        : (n != null ? n : 3);
                boolean ok = CarStatus.get(ctx).writeFanSpeed(spd);
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("window_pos".equals(method)) {
                String which = extras != null ? extras.getString("which", "all") : "all";
                int pos = extras != null ? extras.getInt("pos", 0) : 0;
                if (arg != null && arg.contains(":")) {
                    String[] t = arg.split(":", 2);
                    which = t[0];
                    Integer n = number(t[1]);
                    if (n != null) pos = n;
                }
                boolean ok = CarStatus.get(ctx).writeWindowPos(which, pos);
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("wiper_service".equals(method)) {
                boolean on = extras != null && extras.containsKey("on")
                        ? extras.getBoolean("on")
                        : ("1".equals(arg) || "on".equalsIgnoreCase(arg) || "true".equalsIgnoreCase(arg));
                String res = CarStatus.get(ctx).writeWiperService(on);
                Bundle b = status(ctx);
                b.putString("wiper_result", res);
                b.putBoolean("write_ok", "ok".equals(res));
                return b;
            }
            if ("trunk_open".equals(method)) {
                String which = (arg != null && !arg.isEmpty()) ? arg : "rear";
                String res = CarStatus.get(ctx).openTrunk(which);
                Bundle b = status(ctx);
                b.putString("trunk_result", res);
                b.putBoolean("write_ok", "ok".equals(res));
                return b;
            }
            if ("media_cmd".equals(method)) {
                boolean ok = MediaBridge.execute(ctx, arg);
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("trip_reset".equals(method)) {
                CarStatus.get(ctx).resetDailyTrip();
                return status(ctx);
            }
            if ("device_info".equals(method)) {
                return CarStatus.get(ctx).readDeviceSnapshot(ctx);
            }
            if ("service_mode_enter".equals(method)) {
                overlayEnsured = false;
                HeatProgramRunner.cancelAll();
                StealthMode.enter(ctx);
                Bundle b = new Bundle();
                b.putBoolean("ok", true);
                return b;
            }
            if ("heat_prog_get".equals(method)) {
                return HeatProgramRunner.snapshot(ctx);
            }
            if ("heat_prog_set".equals(method)) {
                String spec = extras != null ? extras.getString("spec", "") : "";
                HeatProgramRunner.save(ctx, arg, spec);
                return HeatProgramRunner.snapshot(ctx);
            }
            if ("ota_stage".equals(method)) {
                android.os.ParcelFileDescriptor pfd = extras != null ? extras.getParcelable("pfd") : null;
                String sha = extras != null ? extras.getString("sha256", "") : "";
                String msg = Installer.stagePendingApk(ctx, pfd, sha);
                Bundle b = new Bundle();
                b.putBoolean("ok", "ok".equals(msg));
                b.putString("message", msg);
                return b;
            }
            if ("ota_install".equals(method)) {
                android.os.ParcelFileDescriptor pfd = extras != null ? extras.getParcelable("pfd") : null;
                String sha = extras != null ? extras.getString("sha256", "") : "";
                String msg = Installer.installFromFd(ctx, pfd, sha);
                Bundle b = new Bundle();
                b.putBoolean("ok", "ok".equals(msg));
                b.putString("message", msg);
                return b;
            }
            if ("store_install".equals(method)) {
                android.os.ParcelFileDescriptor pfd = extras != null ? extras.getParcelable("pfd") : null;
                String sha = extras != null ? extras.getString("sha256", "") : "";
                String pkg = extras != null ? extras.getString("pkg", "") : "";
                String msg = Installer.installStoreApkFromFd(ctx, pfd, sha, pkg);
                Bundle b = new Bundle();
                b.putBoolean("ok", "ok".equals(msg));
                b.putString("message", msg);
                return b;
            }
            if ("store_uninstall".equals(method)) {
                String pkg = extras != null ? extras.getString("pkg", "") : (arg != null ? arg : "");
                String msg = Installer.uninstallStorePkg(ctx, pkg);
                Bundle b = new Bundle();
                b.putBoolean("ok", "ok".equals(msg));
                b.putString("message", msg);
                return b;
            }
            if ("running_user_apps".equals(method)) {
                return TaskMonitor.snapshot(ctx);
            }
            if ("kill_user_app".equals(method)) {
                String pkg = extras != null ? extras.getString("pkg", "") : (arg != null ? arg : "");
                int count = TaskMonitor.kill(ctx, pkg);
                Bundle b = new Bundle();
                b.putInt("killed", count);
                return b;
            }
            if ("speed_sound_set".equals(method) || "custom_sound_set".equals(method)) {
                String target = extras != null ? extras.getString("target", "speed") : "speed";
                if (arg != null && !arg.isEmpty()) target = arg;
                byte[] data = extras != null ? extras.getByteArray("data") : null;
                String name = extras != null ? extras.getString("name", "custom") : "custom";
                String fileName = soundFileForTarget(target);
                String prefKey = soundNameKeyForTarget(target);
                boolean ok = false;
                if (fileName != null && data != null && data.length > 0 && data.length <= 4 * 1024 * 1024) {
                    java.io.File dst = new java.io.File(ctx.getFilesDir(), fileName);
                    try (java.io.FileOutputStream fos = new java.io.FileOutputStream(dst)) {
                        fos.write(data);
                        fos.flush();
                        ctx.getSharedPreferences("overlay", Context.MODE_PRIVATE)
                                .edit().putString(prefKey, name).apply();
                        if ("speed".equals(target)) {
                            OverlayConfig.of(ctx).set("spd_snd=4");
                        } else if ("avas".equals(target) && OverlayConfig.of(ctx).get("avas_on") == 1) {
                            setStockAvasModeAsync(ctx, 0);
                        }
                        ok = true;
                    } catch (Throwable t) {
                        Log.w(CarMode.TAG, "custom_sound_set(" + target + "): " + t);
                    }
                }
                Bundle b = status(ctx);
                b.putBoolean("write_ok", ok);
                return b;
            }
            if ("speed_sound_clear".equals(method) || "custom_sound_clear".equals(method)) {
                String target = (arg != null && !arg.isEmpty()) ? arg : "speed";
                String fileName = soundFileForTarget(target);
                String prefKey = soundNameKeyForTarget(target);
                if (fileName != null) {
                    new java.io.File(ctx.getFilesDir(), fileName).delete();
                    ctx.getSharedPreferences("overlay", Context.MODE_PRIVATE)
                            .edit().remove(prefKey).apply();
                    if ("speed".equals(target) && OverlayConfig.of(ctx).get("spd_snd") == 4) {
                        OverlayConfig.of(ctx).set("spd_snd=2");
                    } else if ("avas".equals(target)) {
                        OverlayConfig.of(ctx).set("avas_on=0");
                        setStockAvasModeAsync(ctx, 1);
                    } else if ("lock".equals(target)) {
                        OverlayConfig.of(ctx).set("lock_snd_on=0");
                    }
                }
                return status(ctx);
            }
            if ("speed_alert_test".equals(method)) {
                OverlayConfig cfg = OverlayConfig.of(ctx);
                android.content.Intent ti = new android.content.Intent(ctx, OverlayService.class);
                ti.putExtra("test_speed_alert", true);
                ti.putExtra("test_spd_kmh", cfg.get("spd_kmh"));
                ti.putExtra("test_spd_snd", cfg.get("spd_snd"));
                try { ctx.startForegroundService(ti); } catch (Throwable t) {
                    try { ctx.startService(ti); } catch (Throwable ignored) { }
                }
                return status(ctx);
            }
            if ("external_sound_test".equals(method)) {
                OverlayConfig cfg = OverlayConfig.of(ctx);
                String target = (arg != null && !arg.isEmpty()) ? arg : "lock";
                android.content.Intent ti = new android.content.Intent(ctx, OverlayService.class);
                ti.putExtra("test_ext_sound", target);
                ti.putExtra("test_ext_vol", "avas".equals(target) ? cfg.get("avas_vol") : cfg.get("lock_vol"));
                try { ctx.startForegroundService(ti); } catch (Throwable t) {
                    try { ctx.startService(ti); } catch (Throwable ignored) { }
                }
                return status(ctx);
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
                String progKey = ("drv".equals(seat) || "driver".equals(seat)) ? "seat_driver"
                        : (("psg".equals(seat) || "passenger".equals(seat)) ? "seat_passenger" : ("seat_" + seat));
                boolean ok;
                if (level > 0 && HeatProgramRunner.isKnownKey(progKey) && HeatProgramRunner.startIfEnabled(ctx, progKey)) {
                    ok = true;
                } else {
                    if (level == 0 && HeatProgramRunner.isKnownKey(progKey)) HeatProgramRunner.cancel(progKey);
                    ok = a.applyNow(seat, level);
                }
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

    private static String soundFileForTarget(String target) {
        if ("speed".equals(target)) return "speed_alert_custom.audio";
        if ("avas".equals(target)) return "avas_custom.audio";
        if ("lock".equals(target)) return "lock_custom.audio";
        return null;
    }

    private static String soundNameKeyForTarget(String target) {
        if ("speed".equals(target)) return "spd_snd_name";
        if ("avas".equals(target)) return "avas_snd_name";
        if ("lock".equals(target)) return "lock_snd_name";
        return "spd_snd_name";
    }

    static void restoreStockAvasIfNeeded(Context ctx) {
        setStockAvasModeAsync(ctx, 1);
    }

    private static void setStockAvasModeAsync(Context ctx, final int mode) {
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            CarMode cm = new CarMode();
            try {
                if (cm.connect(app)) {
                    Object res = cm.audioCall("setAVASMode", mode);
                    Log.i(CarMode.TAG, "avas: setAVASMode(" + mode + ") -> " + res);
                }
            } catch (Throwable t) {
                Log.w(CarMode.TAG, "avas: setAVASMode failed: " + t);
            } finally {
                cm.disconnect();
            }
        }, "avas-mode").start();
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}