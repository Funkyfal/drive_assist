package com.geely.modehelper;

import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.Parcel;
import android.os.ParcelUuid;
import android.os.ResultReceiver;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Enables/disables Wireless CarPlay in com.njda.carplay without modifying /system.
 *
 * Full non-root pipeline:
 *   1. Cleanly restarts com.njda.adapter (clears any stale RFCOMM socket) and com.njda.carplay,
 *      injecting FEATURE_WIRELESS_ENABLE (2) + FEATURE_MDNS_SUPPORT_ENABLE (32768) before
 *      ConnAdaptor's 200ms rebind calls notifyConfigurationUpdated().
 *      (Note: FEATURE_FORCE_MDNS_ENABLE is intentionally NOT set so wired USB CarPlay keeps working.)
 *   2. Starts full 5 GHz Wi-Fi Tethering (channel 149 + dnsmasq DHCP on ap0) via
 *      IConnectivityManager.startTethering(..., ResultReceiver), bypassing ConnAdaptor's crashing
 *      dexmaker ProxyBuilder.
 *   3. Calls IDeviceManager.connectDevice(mac) on com.njda.carplay to initiate outbound RFCOMM
 *      and MFi authentication.
 *   4. Launches CarplayBonjourBridge (RFC-6762 mDNS responder on ap0 + GET /ctrl-int/1/connect)
 *      once CarplayMonitor's AirPlay port 7000 is reachable on ap0.
 */
final class WirelessCarplay {
    private static final String TAG = CarMode.TAG;
    private static final String PREFS = "carplay";
    private static final String KEY_WIRELESS = "wireless_on";
    private static final String KEY_TARGET_MAC = "target_mac";

    private static final String ADAPTER_PKG = "com.njda.adapter";
    private static final String ADAPTER_SVC = "com.njda.adapter.core.AdapterService";
    private static final String CARPLAY_PKG = "com.njda.carplay";
    private static final String CARPLAY_ACTION = "carplay.connection.service";
    private static final String DESCRIPTOR = "com.njda.carplay.connection.IConnectionManager";
    private static final String DEVICE_SERVICE_CLS = "com.njda.carplay.base.devicelist.IDeviceManager";
    private static final String DEVICE_DESCRIPTOR = "com.njda.carplay.connection.devicelist.ICarplayDeviceManager";
    private static final String UUID_IAP2_PHONE = "00000000-DECA-FADE-DECA-DEAFDECACAFE";
    private static final String UUID_CARPLAY_WIRELESS = "1A29EAAB-0173-BC88-1C45-4DE166248D2D";

    private static final int FEATURE_WIRELESS_ENABLE = 2;
    private static final int FEATURE_FORCE_MDNS_ENABLE = 32;
    private static final int FEATURE_MDNS_SUPPORT_ENABLE = 32768;
    private static final int FEATURE_BUFFERED_AUDIO_ENABLE = 4194304;
    private static final int TX_NOTIFY_FEATURE_CONFIG = 3;
    private static final int TX_NOTIFY_CONFIGURATION_UPDATED = 6;
    private static final int TX_NOTIFY_BT_STATE_CHANGE = 9;
    private static final int TX_DEV_DISCONNECT_DEVICE = 4;
    private static final int TX_DEV_CONNECT_DEVICE = 5;

    private static volatile long lastApplyMs = 0L;
    private static volatile long lastTriggerMs = 0L;
    private static volatile String lastTriggerMac = null;
    private static volatile boolean btWatcherRegistered = false;
    private static volatile boolean carplayConnected = false;

    private WirelessCarplay() { }

    static boolean isEnabled(Context ctx) {
        SharedPreferences p = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getBoolean(KEY_WIRELESS, false);
    }

    static String getTargetMac(Context ctx) {
        SharedPreferences p = ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return p.getString(KEY_TARGET_MAC, "");
    }

    static String setTargetMac(Context ctx, String mac) {
        String clean = mac == null ? "" : mac.trim().toUpperCase(Locale.ENGLISH);
        if ("AUTO".equals(clean)) clean = "";
        ctx.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_TARGET_MAC, clean).apply();
        Log.i(TAG, "carplay_wireless: target_mac=" + (clean.isEmpty() ? "auto" : clean));
        return clean.isEmpty() ? "target=auto" : "target=" + clean;
    }

    /** Encodes bonded BT devices as "MAC|Name|connected(0/1);..." for the UI picker. */
    static String encodeBondedDevices() {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null) return "";
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded == null || bonded.isEmpty()) return "";
            Method isConn = null;
            try { isConn = BluetoothDevice.class.getMethod("isConnected"); } catch (Throwable ignored) { }
            StringBuilder sb = new StringBuilder();
            for (BluetoothDevice d : bonded) {
                String addr = d.getAddress();
                if (addr == null || addr.isEmpty()) continue;
                String name = d.getName();
                if (name == null || name.trim().isEmpty()) name = addr;
                name = name.replace("|", " ").replace(";", " ").trim();
                boolean conn = false;
                if (isConn != null) {
                    try {
                        Object v = isConn.invoke(d);
                        conn = v instanceof Boolean && (Boolean) v;
                    } catch (Throwable ignored) { }
                }
                if (sb.length() > 0) sb.append(';');
                sb.append(addr.toUpperCase(Locale.ENGLISH)).append('|').append(name).append('|').append(conn ? '1' : '0');
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    static String setEnabled(Context ctx, boolean enable) {
        Context app = ctx.getApplicationContext();
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_WIRELESS, enable).apply();
        return applyNow(app, enable, null);
    }

    /** Triggers a full clean wireless connect to explicitMac (or saved target / auto). */
    static String connectNow(Context ctx, String explicitMac) {
        Context app = ctx.getApplicationContext();
        if (!isEnabled(app)) {
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(KEY_WIRELESS, true).apply();
        }
        return applyNow(app, true, explicitMac);
    }

    /** Called by ModeHelperService when CarPowerManager reports SUSPEND_EXIT (car woke up). */
    static void onCarWake(Context ctx) {
        final Context app = ctx.getApplicationContext();
        if (!isEnabled(app)) return;
        Log.i(TAG, "carplay_wireless: car wake detected, scheduling reconnect");
        new Thread(() -> {
            try { Thread.sleep(5_000L); } catch (InterruptedException ignored) { return; }
            if (!isEnabled(app) || carplayConnected) return;
            long since = SystemClock.elapsedRealtime() - lastApplyMs;
            if (lastApplyMs > 0L && since < 20_000L) return;
            String res = applyNow(app, true, null);
            Log.i(TAG, "carplay_wireless(wake): " + res);
        }, "cp-wireless-wake").start();
    }

    /** Watches BT ACL_CONNECTED / BOND_BONDED so wireless CarPlay auto-triggers when target phone connects. */
    static void registerBtWatcher(Context ctx) {
        if (btWatcherRegistered) return;
        btWatcherRegistered = true;
        final Context app = ctx.getApplicationContext();
        IntentFilter f = new IntentFilter();
        f.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        f.addAction("com.njda.carplay.broadcast");
        app.registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent intent) {
                if (intent == null) return;
                String act = intent.getAction();
                if ("com.njda.carplay.broadcast".equals(act)) {
                    String notif = intent.getStringExtra("notification");
                    if ("connected".equals(notif)) {
                        carplayConnected = true;
                        Log.i(TAG, "carplay_wireless: session state -> connected");
                    } else if ("disconnected".equals(notif)) {
                        carplayConnected = false;
                        Log.i(TAG, "carplay_wireless: session state -> disconnected");
                    }
                    return;
                }
                if (!isEnabled(app) || carplayConnected) return;
                BluetoothDevice dev = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
                if (dev == null) return;
                if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(act)) {
                    int st = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE);
                    if (st != BluetoothDevice.BOND_BONDED) return;
                } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(act)) {
                    if (dev.getBondState() != BluetoothDevice.BOND_BONDED) return;
                } else {
                    return;
                }
                final String mac = dev.getAddress();
                if (mac == null || mac.isEmpty()) return;
                String savedTarget = getTargetMac(app);
                if (!savedTarget.isEmpty() && !savedTarget.equalsIgnoreCase(mac)) {
                    Log.i(TAG, "carplay_wireless: ignoring BT " + mac + " (target is " + savedTarget + ")");
                    return;
                }
                Log.i(TAG, "carplay_wireless: BT connected " + mac + " (" + dev.getName() + "), scheduling connect");
                new Thread(() -> {
                    try { Thread.sleep(2000L); } catch (InterruptedException ignored) { return; }
                    if (!isEnabled(app) || carplayConnected) return;
                    long since = SystemClock.elapsedRealtime() - lastApplyMs;
                    if (lastApplyMs > 0L && since < 15_000L) {
                        String res = triggerConnect(app, mac);
                        Log.i(TAG, "carplay_wireless(bt-trigger): " + res);
                    } else {
                        String res = applyNow(app, true, mac);
                        Log.i(TAG, "carplay_wireless(bt-apply): " + res);
                    }
                }, "cp-wireless-bt").start();
            }
        }, f);
    }

    /** Re-applies on helper startup after cold boot so wireless init runs cleanly. */
    static void applyDelayedIfEnabled(Context ctx) {
        final Context app = ctx.getApplicationContext();
        if (!isEnabled(app)) return;
        new Thread(() -> {
            try { Thread.sleep(10_000L); } catch (InterruptedException ignored) { return; }
            if (!isEnabled(app)) return;
            long since = SystemClock.elapsedRealtime() - lastApplyMs;
            if (lastApplyMs > 0L && since < 30_000L) {
                Log.i(TAG, "carplay_wireless(boot): skipped (applied " + (since / 1000L) + "s ago)");
                return;
            }
            String res = applyNow(app, true, null);
            Log.i(TAG, "carplay_wireless(boot): " + res);
        }, "cp-wireless-boot").start();
    }

    static String applyNow(Context ctx, boolean enable, String explicitMac) {
        final Context app = ctx.getApplicationContext();
        long now = SystemClock.elapsedRealtime();
        if (enable && lastApplyMs > 0L && now - lastApplyMs < 3_000L) {
            Log.i(TAG, "carplay_wireless: applyNow debounced");
            return "ok (debounced)";
        }
        lastApplyMs = now;

        CarplayBonjourBridge.stop();

        if (!enable) {
            stopSoftAp(app);
            boolean stopped = forceStop(app, CARPLAY_PKG);
            String msg = "ok (wireless=false, restarted=" + stopped + ")";
            Log.i(TAG, "carplay_wireless: " + msg);
            return msg;
        }

        // Cleanly restart ConnAdaptor first so no zombie RFCOMM socket blocks reconnection.
        restartAdapter(app);

        boolean stopped = forceStop(app, CARPLAY_PKG);
        String res = withServiceBinder(app, CARPLAY_ACTION, binder -> {
            // Set FEATURE_WIRELESS_ENABLE (2) + FEATURE_MDNS_SUPPORT_ENABLE (32768) +
            // FEATURE_FORCE_MDNS_ENABLE (32) before ConnAdaptor's 200ms rebind calls
            // notifyConfigurationUpdated() — all 3 are required for SendWiFiInfo + AirPlay.
            transactFeature(binder, FEATURE_WIRELESS_ENABLE, true);
            transactFeature(binder, FEATURE_MDNS_SUPPORT_ENABLE, true);
            transactFeature(binder, FEATURE_FORCE_MDNS_ENABLE, true);
            if (!stopped) {
                transactBtState(binder, true);
            }
            return "ok (wireless=true, restarted=" + stopped + ")";
        });
        Log.i(TAG, "carplay_wireless: " + res);

        if (res.startsWith("ok")) {
            final String macArg = explicitMac;
            new Thread(() -> {
                try { Thread.sleep(1500L); } catch (InterruptedException ignored) { return; }
                if (isEnabled(app)) {
                    String trig = triggerConnect(app, macArg);
                    Log.i(TAG, "carplay_wireless(post-init): " + trig);
                }
            }, "cp-wireless-trigger").start();
        }
        return res;
    }

    /**
     * Brings up 5 GHz SoftAP (ap0 + DHCP), starts CarplayBonjourBridge, and calls
     * ICarplayDeviceManager.connectDevice(mac) to start outbound RFCOMM + AirPlay.
     */
    static String triggerConnect(Context ctx, String explicitMac) {
        final Context app = ctx.getApplicationContext();
        String mac = resolveTargetMac(app, explicitMac);
        if (mac == null) {
            Log.i(TAG, "carplay_wireless: triggerConnect — no target/connected BT device found");
            return "no connected bt device";
        }
        long now = SystemClock.elapsedRealtime();
        if (mac.equalsIgnoreCase(lastTriggerMac) && now - lastTriggerMs < 5_000L) {
            Log.i(TAG, "carplay_wireless: triggerConnect(" + mac + ") debounced");
            return "debounced " + mac;
        }
        lastTriggerMac = mac;
        lastTriggerMs = now;

        final String targetMac = mac;
        boolean apReady = ensureCarplaySoftAp(app);
        Log.i(TAG, "carplay_wireless: ensureCarplaySoftAp -> " + apReady);
        if (apReady) {
            CarplayBonjourBridge.start(app);
        }

        String res = approveWirelessDevice(app, targetMac);
        Log.i(TAG, "carplay_wireless: triggerConnect(" + targetMac + ") -> " + res);
        return res + " (ap=" + apReady + ")";
    }

    private static String resolveTargetMac(Context app, String explicitMac) {
        if (explicitMac != null && !explicitMac.trim().isEmpty() && !"auto".equalsIgnoreCase(explicitMac.trim())) {
            return explicitMac.trim().toUpperCase(Locale.ENGLISH);
        }
        String saved = getTargetMac(app);
        if (!saved.isEmpty()) {
            return saved;
        }
        return findConnectedBtMac();
    }

    private static void restartAdapter(Context app) {
        boolean stopped = forceStop(app, ADAPTER_PKG);
        if (stopped) {
            try { Thread.sleep(350L); } catch (InterruptedException ignored) { }
            try {
                Intent svc = new Intent();
                svc.setComponent(new ComponentName(ADAPTER_PKG, ADAPTER_SVC));
                app.startService(svc);
                Log.i(TAG, "carplay_wireless: restarted " + ADAPTER_PKG);
            } catch (Throwable t) {
                Log.w(TAG, "carplay_wireless: startService(AdapterService) failed: " + t);
            }
            try { Thread.sleep(600L); } catch (InterruptedException ignored) { }
        }
    }

    /**
     * Starts the 5 GHz SoftAP (channel 149) + DHCP directly from modehelper.
     * ConnAdaptor's WirelessDefaultManager.openAp() crashes with
     * "IllegalArgumentException: dexcache == null" from dexmaker ProxyBuilder.
     */
    private static boolean ensureCarplaySoftAp(Context app) {
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (wm == null) return false;

            if (isApEnabled(wm)) {
                Log.i(TAG, "carplay_wireless: SoftAP already enabled");
                return true;
            }

            WifiConfiguration cfg = null;
            try {
                cfg = (WifiConfiguration) wm.getClass().getMethod("getWifiApConfiguration").invoke(wm);
            } catch (Throwable t) {
                Log.w(TAG, "carplay_wireless: getWifiApConfiguration: " + unwrap(t));
            }
            if (cfg == null) cfg = new WifiConfiguration();
            if (cfg.SSID == null || cfg.SSID.trim().isEmpty()) cfg.SSID = "GEELY EX2";
            if (cfg.preSharedKey == null || cfg.preSharedKey.length() < 8) cfg.preSharedKey = "0123456789";
            cfg.allowedKeyManagement.clear();
            cfg.allowedKeyManagement.set(4); // WPA2_PSK
            try {
                Field fBand = WifiConfiguration.class.getField("apBand");
                fBand.setInt(cfg, 1); // AP_BAND_5GHZ
                Field fChan = WifiConfiguration.class.getField("apChannel");
                fChan.setInt(cfg, 149);
            } catch (Throwable t) {
                Log.w(TAG, "carplay_wireless: set 5GHz fields: " + unwrap(t));
            }
            try {
                wm.getClass().getMethod("setWifiApConfiguration", WifiConfiguration.class).invoke(wm, cfg);
                Log.i(TAG, "carplay_wireless: setWifiApConfiguration SSID=" + cfg.SSID + " ch=149");
            } catch (Throwable t) {
                Log.w(TAG, "carplay_wireless: setWifiApConfiguration failed: " + unwrap(t));
            }

            boolean started = invokeStartTethering(app, cm);
            if (started && waitForApEnabled(wm, 4000L)) {
                return true;
            }

            try {
                if (wm.isWifiEnabled()) {
                    wm.setWifiEnabled(false);
                    try { Thread.sleep(400L); } catch (InterruptedException ignored) { }
                }
                Method mStart = wm.getClass().getMethod("startSoftAp", WifiConfiguration.class);
                Object r = mStart.invoke(wm, cfg);
                Log.i(TAG, "carplay_wireless: startSoftAp fallback -> " + r);
            } catch (Throwable t) {
                Log.w(TAG, "carplay_wireless: startSoftAp failed: " + unwrap(t));
            }
            return waitForApEnabled(wm, 3000L);
        } catch (Throwable t) {
            Log.w(TAG, "carplay_wireless: ensureCarplaySoftAp error: " + unwrap(t));
            return false;
        }
    }

    private static boolean invokeStartTethering(Context app, ConnectivityManager cm) {
        if (cm == null) return false;
        ResultReceiver rr = new ResultReceiver(null);
        try {
            Field fSvc = ConnectivityManager.class.getDeclaredField("mService");
            fSvc.setAccessible(true);
            Object svc = fSvc.get(cm);
            if (svc != null) {
                for (Method m : svc.getClass().getMethods()) {
                    if (!"startTethering".equals(m.getName())) continue;
                    Class<?>[] p = m.getParameterTypes();
                    if (p.length == 3 && p[0] == int.class && p[1] == ResultReceiver.class && p[2] == boolean.class) {
                        m.invoke(svc, 0, rr, false);
                        Log.i(TAG, "carplay_wireless: IConnectivityManager.startTethering(3-arg) OK");
                        return true;
                    }
                    if (p.length == 4 && p[0] == int.class && p[1] == ResultReceiver.class && p[2] == boolean.class && p[3] == String.class) {
                        m.invoke(svc, 0, rr, false, app.getPackageName());
                        Log.i(TAG, "carplay_wireless: IConnectivityManager.startTethering(4-arg) OK");
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "carplay_wireless: IConnectivityManager.startTethering failed: " + unwrap(t));
        }
        try {
            Class<?> cbCls = Class.forName("android.net.ConnectivityManager$OnStartTetheringCallback");
            Method m = cm.getClass().getDeclaredMethod("startTethering", int.class, boolean.class, cbCls);
            m.invoke(cm, 0, false, null);
            Log.i(TAG, "carplay_wireless: ConnectivityManager.startTethering OK");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "carplay_wireless: ConnectivityManager.startTethering failed: " + unwrap(t));
        }
        return false;
    }

    private static Throwable unwrap(Throwable t) {
        return (t instanceof java.lang.reflect.InvocationTargetException && t.getCause() != null)
                ? t.getCause() : t;
    }

    private static boolean isApEnabled(WifiManager wm) {
        try {
            int state = (Integer) wm.getClass().getMethod("getWifiApState").invoke(wm);
            return state == 13;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean waitForApEnabled(WifiManager wm, long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (isApEnabled(wm)) {
                Log.i(TAG, "carplay_wireless: SoftAP is READY (state=13)");
                return true;
            }
            try { Thread.sleep(200L); } catch (InterruptedException e) { break; }
        }
        try {
            int st = (Integer) wm.getClass().getMethod("getWifiApState").invoke(wm);
            Log.w(TAG, "carplay_wireless: SoftAP wait timed out, state=" + st);
        } catch (Throwable ignored) { }
        return false;
    }

    private static void stopSoftAp(Context app) {
        try {
            ConnectivityManager cm = (ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                cm.getClass().getDeclaredMethod("stopTethering", int.class).invoke(cm, 0);
            }
        } catch (Throwable ignored) { }
        try {
            WifiManager wm = (WifiManager) app.getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wm.getClass().getMethod("stopSoftAp").invoke(wm);
            }
        } catch (Throwable ignored) { }
    }

    static String approveWirelessDevice(Context ctx, String explicitMac) {
        final Context app = ctx.getApplicationContext();
        String mac = resolveTargetMac(app, explicitMac);
        if (mac == null) return "no connected bt device";
        final String targetMac = mac;
        Intent intent = new Intent();
        intent.setComponent(new ComponentName(CARPLAY_PKG, DEVICE_SERVICE_CLS));
        return withServiceIntent(app, intent, binder -> {
            transactDevice(binder, TX_DEV_CONNECT_DEVICE, targetMac);
            return "connectDevice " + targetMac;
        });
    }

    private static String findConnectedBtMac() {
        try {
            BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
            if (adapter == null || !adapter.isEnabled()) return null;
            Set<BluetoothDevice> bonded = adapter.getBondedDevices();
            if (bonded == null || bonded.isEmpty()) return null;
            Method isConnectedMethod = BluetoothDevice.class.getMethod("isConnected");
            String fallbackConnected = null;
            for (BluetoothDevice d : bonded) {
                boolean conn = false;
                try {
                    Object v = isConnectedMethod.invoke(d);
                    conn = v instanceof Boolean && (Boolean) v;
                } catch (Throwable ignored) { }
                if (!conn) continue;
                String addr = d.getAddress();
                String name = d.getName();
                boolean hasCarplayUuid = false;
                ParcelUuid[] uuids = d.getUuids();
                if (uuids != null) {
                    for (ParcelUuid u : uuids) {
                        String s = u.toString().toUpperCase(Locale.ENGLISH);
                        if (s.contains(UUID_IAP2_PHONE) || s.contains(UUID_CARPLAY_WIRELESS)) {
                            hasCarplayUuid = true;
                            break;
                        }
                    }
                }
                Log.i(TAG, "carplay_wireless: connected BT " + addr + " (" + name + ") carplayUuid=" + hasCarplayUuid);
                if (hasCarplayUuid) return addr;
                if (fallbackConnected == null) fallbackConnected = addr;
            }
            return fallbackConnected;
        } catch (Throwable t) {
            Log.w(TAG, "carplay_wireless: findConnectedBtMac failed: " + t);
            return null;
        }
    }

    private interface BinderCall {
        String run(IBinder binder) throws Exception;
    }

    private static String withServiceBinder(Context app, String action, BinderCall call) {
        Intent intent = new Intent(action);
        intent.setPackage(CARPLAY_PKG);
        return withServiceIntent(app, intent, call);
    }

    private static String withServiceIntent(Context app, Intent intent, BinderCall call) {
        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicReference<IBinder> ref = new AtomicReference<>();

        ServiceConnection conn = new ServiceConnection() {
            @Override public void onServiceConnected(ComponentName name, IBinder service) {
                ref.set(service);
                latch.countDown();
            }
            @Override public void onServiceDisconnected(ComponentName name) { }
        };

        boolean bound = false;
        try {
            bound = app.bindService(intent, conn, Context.BIND_AUTO_CREATE);
            if (!bound) {
                Log.w(TAG, "carplay_wireless: bindService returned false");
                return "bind failed";
            }
            if (!latch.await(5, TimeUnit.SECONDS)) {
                Log.w(TAG, "carplay_wireless: bind timed out");
                return "bind timeout";
            }
            IBinder binder = ref.get();
            if (binder == null) return "null binder";
            return call.run(binder);
        } catch (Throwable t) {
            Log.w(TAG, "carplay_wireless: " + t);
            return "error: " + t.getMessage();
        } finally {
            if (bound) {
                try { app.unbindService(conn); } catch (Throwable ignored) { }
            }
        }
    }

    private static boolean forceStop(Context ctx, String pkg) {
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            Method m = ActivityManager.class.getMethod("forceStopPackage", String.class);
            m.invoke(am, pkg);
            Log.i(TAG, "carplay_wireless: forceStopPackage(" + pkg + ") OK");
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "carplay_wireless: forceStopPackage failed: " + t);
            return false;
        }
    }

    private static void transactFeature(IBinder binder, int feature, boolean enable) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt(feature);
            data.writeInt(enable ? 1 : 0);
            if (!binder.transact(TX_NOTIFY_FEATURE_CONFIG, data, reply, 0)) {
                throw new IllegalStateException("transact notifyFeatureConfig returned false");
            }
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static void transactConfigUpdated(IBinder binder) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            if (!binder.transact(TX_NOTIFY_CONFIGURATION_UPDATED, data, reply, 0)) {
                throw new IllegalStateException("transact notifyConfigurationUpdated returned false");
            }
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static void transactBtState(IBinder binder, boolean enabled) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DESCRIPTOR);
            data.writeInt(enabled ? 1 : 0);
            binder.transact(TX_NOTIFY_BT_STATE_CHANGE, data, reply, 0);
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }

    private static void transactDevice(IBinder binder, int txCode, String mac) throws Exception {
        Parcel data = Parcel.obtain();
        Parcel reply = Parcel.obtain();
        try {
            data.writeInterfaceToken(DEVICE_DESCRIPTOR);
            data.writeInt(1); // non-null CarplayDevice Parcelable
            data.writeString("iPhone");
            data.writeString(mac);
            data.writeString("UNKNOWN");
            data.writeByte((byte) 0);
            data.writeByte((byte) 1);
            data.writeByte((byte) 1);
            if (!binder.transact(txCode, data, reply, 0)) {
                throw new IllegalStateException("transact device(" + txCode + ") returned false");
            }
            reply.readException();
        } finally {
            data.recycle();
            reply.recycle();
        }
    }
}
