package com.geely.modehelper;

import android.car.Car;
import android.car.hardware.CarPropertyValue;
import android.car.hardware.property.CarPropertyManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Locale;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * Service / Dealer Stealth Mode ("Режим ТО"):
 *  - Hides Smart Geely app icon (disables MainActivity & HomeAlias), stops OverlayService
 *    (hiding top bar, climate numbers, speed alerts, voice assistant, custom AVAS),
 *    restores stock AVAS, and disables ADB.
 *  - Stays hidden across sleep/wake/reboot until EITHER:
 *      (A) Offline trigger: 5 rapid presses of the steering-wheel Voice button (0x2140a635)
 *          within 6 seconds while in Park (gear == 4), OR
 *      (B) Online trigger: Admin clicks "Выйти из ТО" in Car-Admin-App (polled every ~25s
 *          when internet is available).
 */
final class StealthMode {
    private static final String TAG = CarMode.TAG;
    private static final String PREFS = "modehelper";
    private static final String KEY_ACTIVE = "service_mode_active";
    private static final String KEY_SAVED_HOME = "service_mode_saved_home";
    private static final String KEY_VIN = "service_mode_vin";
    private static final String KEY_HIDDEN_PKGS = "service_mode_hidden_pkgs";

    private static final String APP_PKG = "com.geely.assist.app";
    private static final String APP_MAIN = "com.geely.assist.app.MainActivity";
    private static final String APP_HOME = "com.geely.assist.app.HomeAlias";
    private static final String STOCK_LAUNCHER = "com.flyme.auto.wallpaperlauncher";

    private static final String SERVER_URL = "https://smart-geely.duckdns.org";
    private static final int PROP_MCU_VOICE_KEY = 0x2140a635;
    private static final int UNLOCK_PRESSES = 5;
    private static final long UNLOCK_WINDOW_MS = 6_000L;

    private static final long[] pressTimes = new long[UNLOCK_PRESSES];
    private static int pressCount = 0;
    private static long lastPressMs = 0L;
    private static long lastCloudPollMs = 0L;

    private static volatile boolean watcherArmed = false;
    private static BroadcastReceiver voiceBroadcastRx;
    private static Car vhalCar;
    private static CarPropertyManager vhalCpm;
    private static volatile SSLSocketFactory customSslFactory;

    private StealthMode() { }

    static boolean isActive(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ACTIVE, false);
    }

    /** Enters Service / Dealer Stealth Mode immediately. */
    static void enter(Context ctx) {
        final Context app = ctx.getApplicationContext();
        SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        PackageManager pm = app.getPackageManager();

        // Remember whether HomeAlias was enabled so we restore exact user preference on exit
        boolean homeWasEnabled = false;
        try {
            int st = pm.getComponentEnabledSetting(new ComponentName(APP_PKG, APP_HOME));
            homeWasEnabled = (st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED);
        } catch (Throwable ignored) { }

        // Read VIN before hiding so remote check-in works even while hidden
        String vin = sp.getString(KEY_VIN, "");
        try {
            Bundle snap = CarStatus.get(app).readDeviceSnapshot(app);
            String v = snap.getString("vin", "");
            if (v != null && !v.isEmpty() && !"UNKNOWN".equals(v)) vin = v;
        } catch (Throwable ignored) { }

        sp.edit()
                .putBoolean(KEY_ACTIVE, true)
                .putBoolean(KEY_SAVED_HOME, homeWasEnabled)
                .putString(KEY_VIN, vin)
                .apply();

        Log.i(TAG, "stealth: ENTERING Service Mode (vin=" + vin + ", homeWas=" + homeWasEnabled + ")");

        // 1. Stop OverlayService (removes top bar, climate numbers, AVAS, speed alert, voice)
        try {
            app.stopService(new Intent(app, OverlayService.class));
        } catch (Throwable t) { Log.w(TAG, "stealth: stopOverlay: " + t); }

        // 2. Restore stock AVAS
        try {
            SettingsProvider.restoreStockAvasIfNeeded(app);
        } catch (Throwable ignored) { }

        // 3. Disable ADB
        try {
            AdbControl.set(app, false, 0);
        } catch (Throwable t) { Log.w(TAG, "stealth: adb off: " + t); }

        // 4. Hide Smart Geely launcher icon & HomeAlias, plus all installed third-party user apps,
        //    and scrub them from Recent Tasks
        setComponentEnabled(pm, APP_HOME, false);
        setComponentEnabled(pm, APP_MAIN, false);
        removePackageFromRecentsAndStop(app, APP_PKG);
        hideThirdPartyApps(app, sp);

        // 5. Return to stock Geely home screen
        try {
            Intent home = pm.getLaunchIntentForPackage(STOCK_LAUNCHER);
            if (home == null) {
                home = new Intent(Intent.ACTION_MAIN);
                home.addCategory(Intent.CATEGORY_HOME);
            }
            home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            app.startActivity(home);
        } catch (Throwable ignored) { }

        // 6. Ensure headless ModeHelperService is running to listen for 5x voice key & remote unlock
        try {
            Intent svc = new Intent(app, ModeHelperService.class);
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(svc);
            else app.startService(svc);
        } catch (Throwable ignored) { }

        ensureUnlockWatcher(app);

        // 7. Best-effort report service_mode=true to Car-Admin-App
        final String fVin = vin;
        if (fVin != null && !fVin.isEmpty()) {
            new Thread(() -> reportServiceModeToServer(fVin, true), "stealth-report").start();
        }
    }

    /** Exits Service / Dealer Stealth Mode and restores Smart Geely completely. */
    static void exit(Context ctx, boolean notifyServer) {
        final Context app = ctx.getApplicationContext();
        SharedPreferences sp = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!sp.getBoolean(KEY_ACTIVE, false)) return;

        boolean restoreHome = sp.getBoolean(KEY_SAVED_HOME, false);
        String vin = sp.getString(KEY_VIN, "");
        sp.edit().putBoolean(KEY_ACTIVE, false).apply();
        pressCount = 0;

        Log.i(TAG, "stealth: EXITING Service Mode (restoreHome=" + restoreHome + ")");

        PackageManager pm = app.getPackageManager();
        // 1. Re-enable Smart Geely icon (and HomeAlias if it was enabled before)
        setComponentEnabled(pm, APP_MAIN, true);
        if (restoreHome) {
            setComponentEnabled(pm, APP_HOME, true);
        }
        // 1b. Restore all third-party user apps hidden during Service Mode
        restoreThirdPartyApps(app, sp);

        // 2. Restart OverlayService
        try {
            Intent ov = new Intent(app, OverlayService.class);
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(ov);
            else app.startService(ov);
        } catch (Throwable t) { Log.w(TAG, "stealth: startOverlay: " + t); }

        // 3. Restore user's persistent Wi-Fi ADB setting
        try {
            boolean wantAdb = app.getSharedPreferences("overlay", Context.MODE_PRIVATE)
                    .getBoolean("adb_want_on", true);
            AdbControl.setIndefinite(app, wantAdb);
        } catch (Throwable ignored) { }

        // 4. Launch Smart Geely so user immediately sees it restored
        try {
            Intent launch = new Intent(Intent.ACTION_MAIN);
            launch.addCategory(Intent.CATEGORY_LAUNCHER);
            launch.setComponent(new ComponentName(APP_PKG, APP_MAIN));
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            app.startActivity(launch);
        } catch (Throwable t) { Log.w(TAG, "stealth: launch app: " + t); }

        // 5. Notify server if triggered offline via 5x voice key
        if (notifyServer && vin != null && !vin.isEmpty()) {
            new Thread(() -> reportServiceModeToServer(vin, false), "stealth-report").start();
        }
    }

    /** Called periodically from ModeHelperService.pollLoop(). */
    static void tickFromHelper(Context ctx, CarMode car) {
        boolean active = isActive(ctx);
        if (active) ensureUnlockWatcher(ctx);

        long now = SystemClock.elapsedRealtime();
        long interval = active ? 25_000L : 45_000L;
        if (now - lastCloudPollMs < interval) return;
        if (!isNetworkOnline(ctx)) return;
        lastCloudPollMs = now;

        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String vin = sp.getString(KEY_VIN, "");
        if (vin == null || vin.isEmpty()) {
            try {
                Bundle snap = CarStatus.get(ctx).readDeviceSnapshot(ctx);
                String v = snap.getString("vin", "");
                if (v != null && !v.isEmpty() && !"UNKNOWN".equals(v)) {
                    vin = v;
                    sp.edit().putString(KEY_VIN, vin).apply();
                }
            } catch (Throwable ignored) { }
        }
        if (vin == null || vin.isEmpty()) return;

        Boolean remoteServiceMode = fetchRemoteServiceMode(vin);
        if (remoteServiceMode == null) return;
        if (active && !remoteServiceMode) {
            Log.i(TAG, "stealth: Admin disabled Service Mode remotely -> exiting!");
            exit(ctx, false);
        } else if (!active && remoteServiceMode) {
            // Only enter remotely while parked/stationary so we never interrupt driving
            try {
                Bundle st = CarStatus.get(ctx).read(1, 4);
                float spd = st != null ? st.getFloat("speed", 0f) : 0f;
                if (!Float.isNaN(spd) && spd > 2f) return;
            } catch (Throwable ignored) { }
            Log.i(TAG, "stealth: Admin enabled Service Mode remotely -> entering!");
            enter(ctx);
        }
    }

    /** Arms the offline 5x steering-wheel Voice button listener inside ModeHelperService. */
    static synchronized void ensureUnlockWatcher(final Context ctx) {
        if (watcherArmed) return;
        watcherArmed = true;
        final Context app = ctx.getApplicationContext();

        // 1. Broadcast fallback
        try {
            voiceBroadcastRx = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent intent) {
                    if (isActive(app)) onVoiceKeyPressed(app, "broadcast");
                }
            };
            app.registerReceiver(voiceBroadcastRx, new IntentFilter("ecarx.intent.action.ECARX_KEY_RVOICEASSIST_EVENT"));
        } catch (Throwable ignored) { }

        // 2. Direct VHAL MCU_KEY_CODE_VOICE_CTRL (0x2140a635) callback
        new Thread(() -> {
            try {
                vhalCar = Car.createCar(app, new ServiceConnection() {
                    public void onServiceConnected(ComponentName n, IBinder b) { }
                    public void onServiceDisconnected(ComponentName n) { vhalCpm = null; }
                });
                vhalCar.connect();
                for (int i = 0; i < 60 && !vhalCar.isConnected(); i++) Thread.sleep(100);
                if (!vhalCar.isConnected()) { watcherArmed = false; return; }
                vhalCpm = (CarPropertyManager) vhalCar.getCarManager(Car.PROPERTY_SERVICE);
                if (vhalCpm == null) { watcherArmed = false; return; }
                vhalCpm.registerCallback(new CarPropertyManager.CarPropertyEventCallback() {
                    @Override public void onChangeEvent(CarPropertyValue value) {
                        if (!isActive(app) || value == null || value.getValue() == null) return;
                        Object v = value.getValue();
                        int code = (v instanceof Number) ? ((Number) v).intValue() : -1;
                        if (code == 1) onVoiceKeyPressed(app, "vhal");
                    }
                    @Override public void onErrorEvent(int propId, int zone) { }
                }, PROP_MCU_VOICE_KEY, CarPropertyManager.SENSOR_RATE_ONCHANGE);
                Log.i(TAG, "stealth: 5x voice-key unlock watcher armed");
            } catch (Throwable t) {
                watcherArmed = false;
                Log.w(TAG, "stealth: watcher failed: " + t);
            }
        }, "stealth-voice-watcher").start();
    }

    private static synchronized void onVoiceKeyPressed(Context app, String src) {
        long now = SystemClock.elapsedRealtime();
        // Debounce duplicate broadcast+VHAL event for the same physical press (250ms)
        if (now - lastPressMs < 250L) return;
        lastPressMs = now;

        // Require Park (gear == 4) if gear is readable, so driving voice presses don't accidentally count
        try {
            Bundle st = CarStatus.get(app).read(1, 4);
            int gear = st != null ? st.getInt("gear", -1) : -1;
            if (gear > 0 && gear != 4) {
                pressCount = 0;
                return;
            }
        } catch (Throwable ignored) { }

        if (pressCount < UNLOCK_PRESSES) {
            pressTimes[pressCount++] = now;
        } else {
            System.arraycopy(pressTimes, 1, pressTimes, 0, UNLOCK_PRESSES - 1);
            pressTimes[UNLOCK_PRESSES - 1] = now;
        }
        Log.i(TAG, "stealth: voice key press #" + pressCount + " (" + src + ")");

        if (pressCount >= UNLOCK_PRESSES && (now - pressTimes[0]) <= UNLOCK_WINDOW_MS) {
            Log.i(TAG, "stealth: 5x voice key combo detected -> exiting Service Mode!");
            pressCount = 0;
            exit(app, true);
        }
    }

    static boolean isThirdPartyUserApp(android.content.pm.ApplicationInfo ai) {
        if (ai == null || ai.packageName == null) return false;
        if ((ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0) return false;
        if ((ai.flags & android.content.pm.ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0) return false;
        String pkg = ai.packageName;
        if (pkg.equals(APP_PKG) || pkg.equals("com.geely.modehelper") || pkg.equals("com.geely.drivemem")) return false;
        if (pkg.startsWith("com.flyme.") || pkg.startsWith("com.ecarx.")
                || pkg.startsWith("com.njda.") || pkg.startsWith("com.android.") || pkg.equals("android")) return false;
        return true;
    }

    private static void hideThirdPartyApps(Context app, SharedPreferences sp) {
        try {
            PackageManager pm = app.getPackageManager();
            java.util.List<android.content.pm.ApplicationInfo> installed = pm.getInstalledApplications(0);
            java.util.Set<String> hidden = new java.util.HashSet<>(
                    sp.getStringSet(KEY_HIDDEN_PKGS, java.util.Collections.emptySet()));
            for (android.content.pm.ApplicationInfo ai : installed) {
                if (!isThirdPartyUserApp(ai)) continue;
                String pkg = ai.packageName;
                try {
                    int cur = pm.getApplicationEnabledSetting(pkg);
                    if (cur != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER
                            && cur != PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                        pm.setApplicationEnabledSetting(pkg,
                                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, 0);
                        hidden.add(pkg);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "stealth: disable " + pkg + ": " + t);
                }
                removePackageFromRecentsAndStop(app, pkg);
            }
            sp.edit().putStringSet(KEY_HIDDEN_PKGS, hidden).apply();
            Log.i(TAG, "stealth: hid " + hidden.size() + " third-party apps: " + hidden);
        } catch (Throwable t) {
            Log.w(TAG, "stealth: hideThirdPartyApps failed: " + t);
        }
    }

    private static void restoreThirdPartyApps(Context app, SharedPreferences sp) {
        try {
            PackageManager pm = app.getPackageManager();
            java.util.Set<String> hidden = sp.getStringSet(KEY_HIDDEN_PKGS, null);
            if (hidden == null || hidden.isEmpty()) return;
            for (String pkg : hidden) {
                try {
                    pm.setApplicationEnabledSetting(pkg,
                            PackageManager.COMPONENT_ENABLED_STATE_ENABLED, 0);
                } catch (Throwable t) {
                    Log.w(TAG, "stealth: enable " + pkg + ": " + t);
                }
            }
            sp.edit().remove(KEY_HIDDEN_PKGS).apply();
            Log.i(TAG, "stealth: restored " + hidden.size() + " third-party apps");
        } catch (Throwable t) {
            Log.w(TAG, "stealth: restoreThirdPartyApps failed: " + t);
        }
    }

    /** Removes a package from Android Recents and force-stops it via system-uid ActivityManager. */
    static void removePackageFromRecentsAndStop(Context app, String targetPkg) {
        try {
            android.app.ActivityManager am = (android.app.ActivityManager)
                    app.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return;
            java.util.List<android.app.ActivityManager.RecentTaskInfo> tasks = null;
            try {
                tasks = am.getRecentTasks(30, android.app.ActivityManager.RECENT_WITH_EXCLUDED);
            } catch (Throwable ignored) { }
            if (tasks != null) {
                java.lang.reflect.Method removeTask = null;
                try {
                    removeTask = android.app.ActivityManager.class.getMethod("removeTask", int.class);
                } catch (Throwable ignored) { }
                for (android.app.ActivityManager.RecentTaskInfo t : tasks) {
                    String pkg = null;
                    if (t.baseIntent != null && t.baseIntent.getComponent() != null) {
                        pkg = t.baseIntent.getComponent().getPackageName();
                    } else if (t.origActivity != null) {
                        pkg = t.origActivity.getPackageName();
                    }
                    if (targetPkg.equals(pkg) && removeTask != null) {
                        int tid = t.persistentId > 0 ? t.persistentId : t.id;
                        if (tid > 0) {
                            try { removeTask.invoke(am, tid); } catch (Throwable ignored) { }
                        }
                    }
                }
            }
            try {
                android.app.ActivityManager.class.getMethod("forceStopPackage", String.class)
                        .invoke(am, targetPkg);
            } catch (Throwable ignored) { }
        } catch (Throwable t) {
            Log.w(TAG, "stealth: cleanup recents (" + targetPkg + "): " + t);
        }
    }

    private static void setComponentEnabled(PackageManager pm, String cls, boolean enabled) {
        try {
            pm.setComponentEnabledSetting(
                    new ComponentName(APP_PKG, cls),
                    enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP);
        } catch (Throwable t) {
            Log.w(TAG, "stealth: setComponentEnabled(" + cls + "," + enabled + "): " + t);
        }
    }

    private static boolean isNetworkOnline(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkInfo ni = cm.getActiveNetworkInfo();
            return ni != null && ni.isConnected();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void reportServiceModeToServer(String vin, boolean enabled) {
        HttpURLConnection conn = null;
        try {
            JSONObject body = new JSONObject();
            body.put("vin", vin);
            body.put("service_mode", enabled);
            conn = openHttps(SERVER_URL + "/api/v1/device/service-mode");
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                os.flush();
            }
            int code = conn.getResponseCode();
            Log.i(TAG, "stealth: report service_mode=" + enabled + " -> HTTP " + code);
        } catch (Throwable t) {
            Log.w(TAG, "stealth: report failed: " + t);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static Boolean fetchRemoteServiceMode(String vin) {
        HttpURLConnection conn = null;
        try {
            JSONObject body = new JSONObject();
            body.put("vin", vin);
            conn = openHttps(SERVER_URL + "/api/v1/device/checkin");
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                os.flush();
            }
            if (conn.getResponseCode() != 200) return null;
            ByteArrayOutputStream baos = new ByteArrayOutputStream(512);
            byte[] buf = new byte[2048];
            int n;
            try (InputStream is = conn.getInputStream()) {
                while ((n = is.read(buf)) > 0) baos.write(buf, 0, n);
            }
            JSONObject resp = new JSONObject(new String(baos.toByteArray(), StandardCharsets.UTF_8));
            if (resp.has("service_mode")) {
                return resp.getBoolean("service_mode");
            }
        } catch (Throwable t) {
            Log.w(TAG, "stealth: remote poll failed: " + t);
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    private static HttpURLConnection openHttps(String urlStr) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(8_000);
        conn.setReadTimeout(10_000);
        if (conn instanceof HttpsURLConnection) {
            SSLSocketFactory sf = getSslFactory();
            if (sf != null) ((HttpsURLConnection) conn).setSSLSocketFactory(sf);
        }
        return conn;
    }

    private static SSLSocketFactory getSslFactory() {
        if (customSslFactory != null) return customSslFactory;
        try {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            Certificate isrg = cf.generateCertificate(
                    new ByteArrayInputStream(ISRG_ROOT_X1_PEM.getBytes(StandardCharsets.US_ASCII)));
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            ks.setCertificateEntry("isrg_root_x1", isrg);
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, tmf.getTrustManagers(), null);
            customSslFactory = sc.getSocketFactory();
        } catch (Throwable ignored) { }
        return customSslFactory;
    }

    // Standard public Let's Encrypt ISRG Root X1 CA (valid until 2035) for Android 9 compatibility
    private static final String ISRG_ROOT_X1_PEM =
            "-----BEGIN CERTIFICATE-----\n" +
            "MIIFazCCA1OgAwIBAgIRAIIQz7DSQONZRGPgu2OCiwAwDQYJKoZIhvcNAQELBQAw\n" +
            "TzELMAkGA1UEBhMCVVMxKTAnBgNVBAoTIEludGVybmV0IFNlY3VyaXR5IFJlc2Vh\n" +
            "cmNoIEdyb3VwMRUwEwYDVQQDEwxJU1JHIFJvb3QgWDEwHhcNMTUwNjA0MTEwNDM4\n" +
            "WhcNMzUwNjA0MTEwNDM4WjBPMQswCQYDVQQGEwJVUzEpMCcGA1UEChMgSW50ZXJu\n" +
            "ZXQgU2VjdXJpdHkgUmVzZWFyY2ggR3JvdXAxFTATBgNVBAMTDElTUkcgUm9vdCBY\n" +
            "MTCCAiIwDQYJKoZIhvcNAQEBBQADggIPADCCAgoCggIBAK3oJHP0FDfzm54rVygc\n" +
            "h77ct984kIxuPOZXoHj3dcKi/vVqbvYATyjb3miGbESTtrFj/RQSa78f0uoxmyF+\n" +
            "0TM8ukj13Xnfs7j/EvEhmkvBioZxaUpmZmyPfjxwv60pIgbz5MDmgK7iS4+3mX6U\n" +
            "A5/TR5d8mUgjU+g4rk8Kb4Mu0UlXjIB0ttov0DiNewNwIRt18jA8+o+u3dpjq+sW\n" +
            "T8KOEUt+zwvo/7V3LvSye0rgTBIlDHCNAymg4VMk7BPZ7hm/ELNKjD+Jo2FR3qyH\n" +
            "B5T0Y3HsLuJvW5iB4YlcNHlsdu87kGJ55tukmi8mxdAQ4Q7e2RCOFvu396j3x+UC\n" +
            "B5iPNgiV5+I3lg02dZ77DnKxHZu8A/lJBdiB3QW0KtZB6awBdpUKD9jf1b0SHzUv\n" +
            "KBds0pjBqAlkd25HN7rOrFleaJ1/ctaJxQZBKT5ZPt0m9STJEadao0xAH0ahmbWn\n" +
            "OlFuhjuefXKnEgV4We0+UXgVCwOPjdAvBbI+e0ocS3MFEvzG6uBQE3xDk3SzynTn\n" +
            "jh8BCNAw1FtxNrQHusEwMFxIt4I7mKZ9YIqioymCzLq9gwQbooMDQaHWBfEbwrbw\n" +
            "qHyGO0aoSCqI3Haadr8faqU9GY/rOPNk3sgrDQoo//fb4hVC1CLQJ13hef4Y53CI\n" +
            "rU7m2Ys6xt0nUW7/vGT1M0NPAgMBAAGjQjBAMA4GA1UdDwEB/wQEAwIBBjAPBgNV\n" +
            "HRMBAf8EBTADAQH/MB0GA1UdDgQWBBR5tFnme7bl5AFzgAiIyBpY9umbbjANBgkq\n" +
            "hkiG9w0BAQsFAAOCAgEAVR9YqbyyqFDQDLHYGmkgJykIrGF1XIpu+ILlaS/V9lZL\n" +
            "ubhzEFnTIZd+50xx+7LSYK05qAvqFyFWhfFQDlnrzuBZ6brJFe+GnY+EgPbk6ZGQ\n" +
            "3BebYhtF8GaV0nxvwuo77x/Py9auJ/GpsMiu/X1+mvoiBOv/2X/qkSsisRcOj/KK\n" +
            "NFtY2PwByVS5uCbMiogziUwthDyC3+6WVwW6LLv3xLfHTjuCvjHIInNzktHCgKQ5\n" +
            "ORAzI4JMPJ+GslWYHb4phowim57iaztXOoJwTdwJx4nLCgdNbOhdjsnvzqvHu7Ur\n" +
            "TkXWStAmzOVyyghqpZXjFaH3pO3JLF+l+/+sKAIuvtd7u+Nxe5AW0wdeRlN8NwdC\n" +
            "jNPElpzVmbUq4JUagEiuTDkHzsxHpFKVK7q4+63SM1N95R1NbdWhscdCb+ZAJzVc\n" +
            "oyi3B43njTOQ5yOf+1CceWxG1bQVs5ZufpsMljq4Ui0/1lvh+wjChP4kqKOJ2qxq\n" +
            "4RgqsahDYVvTH9w7jXbyLeiNdd8XM2w9U/t7y0Ff/9yi0GE44Za4rF2LN9d11TPA\n" +
            "mRGunUHBcnWEvgJBQl9nJEiU0Zsnvgc/ubhPgXRR4Xq37Z0j4r7g1SgEEzwxA57d\n" +
            "emyPxgcYxn/eR44/KJ4EBs+lVDR3veyJm+kXQ99b21/+jh5Xos1AnX5iItreGCc=\n" +
            "-----END CERTIFICATE-----\n";
}
