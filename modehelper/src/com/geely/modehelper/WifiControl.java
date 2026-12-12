package com.geely.modehelper;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.ScanResult;
import android.net.wifi.SupplicantState;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.util.Log;

import com.geely.assist.core.WifiNetworks;
import com.geely.assist.core.WifiNetworks.Item;
import com.geely.assist.core.WifiNetworks.RawScan;
import com.geely.assist.core.WifiNetworks.SavedNet;

import java.util.ArrayList;
import java.util.List;

/**
 * Privileged Wi-Fi status, scan, toggle, connect, and forget helper running in
 * modehelper (uid 1000). Exposed to assistapp and OverlayService via SettingsProvider.
 */
@SuppressWarnings("deprecation")
final class WifiControl {
    private static final String TAG = CarMode.TAG;

    private WifiControl() { }

    static final class Summary {
        final boolean enabled;
        final boolean connected;
        final String ssid;
        final String ip;
        final int rssi;
        final int level;
        final int netId;

        Summary(boolean enabled, boolean connected, String ssid, String ip,
                int rssi, int level, int netId) {
            this.enabled = enabled;
            this.connected = connected;
            this.ssid = ssid;
            this.ip = ip;
            this.rssi = rssi;
            this.level = level;
            this.netId = netId;
        }
    }

    static Summary summary(Context ctx) {
        WifiManager wm = wifi(ctx);
        if (wm == null) return new Summary(false, false, "", "", -127, 0, -1);
        boolean enabled = false;
        try { enabled = wm.isWifiEnabled(); }
        catch (Throwable t) { Log.w(TAG, "wifi: isWifiEnabled: " + t); }

        if (!enabled) return new Summary(false, false, "", "", -127, 0, -1);

        WifiInfo info = null;
        try { info = wm.getConnectionInfo(); }
        catch (Throwable t) { Log.w(TAG, "wifi: getConnectionInfo: " + t); }

        String ssid = info != null ? WifiNetworks.stripQuotes(info.getSSID()) : "";
        int netId = info != null ? info.getNetworkId() : -1;
        int rssi = info != null ? info.getRssi() : -127;
        String ip = info != null ? WifiNetworks.formatIp(info.getIpAddress()) : "";
        boolean supplicantOk = info != null
                && info.getSupplicantState() == SupplicantState.COMPLETED
                && netId != -1
                && !ssid.isEmpty();
        boolean connected = supplicantOk && (hasWifiTransport(ctx) || !ip.isEmpty());
        return new Summary(true, connected, connected ? ssid : "", ip, rssi,
                WifiNetworks.signalLevel(rssi), netId);
    }

    static Bundle list(Context ctx) {
        WifiManager wm = wifi(ctx);
        Summary s = summary(ctx);
        Bundle b = new Bundle();
        b.putBoolean("enabled", s.enabled);
        b.putInt("state", wm != null ? safeState(wm) : WifiManager.WIFI_STATE_UNKNOWN);
        b.putBoolean("connected", s.connected);
        b.putString("ssid", s.ssid);
        b.putString("ip", s.ip);
        b.putInt("rssi", s.rssi);
        b.putInt("level", s.level);

        if (wm == null || !s.enabled) {
            putEmptyList(b);
            return b;
        }

        List<RawScan> scans = new ArrayList<>();
        try {
            List<ScanResult> raw = wm.getScanResults();
            if (raw != null) {
                for (ScanResult r : raw) {
                    if (r != null && r.SSID != null && !r.SSID.isEmpty()) {
                        scans.add(new RawScan(r.SSID, r.level, r.capabilities));
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "wifi: getScanResults: " + t);
        }

        List<SavedNet> saved = new ArrayList<>();
        try {
            List<WifiConfiguration> configs = wm.getConfiguredNetworks();
            if (configs != null) {
                for (WifiConfiguration c : configs) {
                    if (c == null) continue;
                    String name = WifiNetworks.stripQuotes(c.SSID);
                    if (name.isEmpty()) continue;
                    boolean sec = !c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.NONE)
                            || (c.wepKeys != null && c.wepKeys[0] != null);
                    boolean eap = c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.WPA_EAP)
                            || c.allowedKeyManagement.get(WifiConfiguration.KeyMgmt.IEEE8021X);
                    saved.add(new SavedNet(name, c.networkId, sec, eap));
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "wifi: getConfiguredNetworks: " + t);
        }

        List<Item> items = WifiNetworks.merge(scans, saved,
                s.connected ? s.ssid : "", s.rssi, s.netId);
        int n = items.size();
        String[] ssids = new String[n];
        int[] levels = new int[n];
        boolean[] secured = new boolean[n];
        boolean[] eap = new boolean[n];
        boolean[] savedFlags = new boolean[n];
        boolean[] connFlags = new boolean[n];
        int[] netIds = new int[n];
        String[] caps = new String[n];
        for (int i = 0; i < n; i++) {
            Item it = items.get(i);
            ssids[i] = it.ssid;
            levels[i] = it.level;
            secured[i] = it.secured;
            eap[i] = it.eap;
            savedFlags[i] = it.saved;
            connFlags[i] = it.connected;
            netIds[i] = it.networkId;
            caps[i] = it.capabilities;
        }
        b.putStringArray("ssids", ssids);
        b.putIntArray("levels", levels);
        b.putBooleanArray("secured", secured);
        b.putBooleanArray("eap", eap);
        b.putBooleanArray("saved", savedFlags);
        b.putBooleanArray("connected_flags", connFlags);
        b.putIntArray("net_ids", netIds);
        b.putStringArray("caps", caps);
        return b;
    }

    static Bundle setEnabled(Context ctx, boolean enabled) {
        WifiManager wm = wifi(ctx);
        boolean ok = false;
        if (wm != null) {
            try {
                ok = wm.setWifiEnabled(enabled);
                if (ok && enabled) {
                    try { wm.startScan(); } catch (Throwable ignored) { }
                }
            } catch (Throwable t) {
                Log.w(TAG, "wifi: setWifiEnabled(" + enabled + "): " + t);
            }
        }
        Bundle b = list(ctx);
        b.putBoolean("ok", ok);
        return b;
    }

    static Bundle scan(Context ctx) {
        WifiManager wm = wifi(ctx);
        boolean ok = false;
        if (wm != null) {
            try { ok = wm.startScan(); }
            catch (Throwable t) { Log.w(TAG, "wifi: startScan: " + t); }
        }
        Bundle b = list(ctx);
        b.putBoolean("ok", ok);
        return b;
    }

    static Bundle connect(Context ctx, String rawSsid, String password, int netId, String caps) {
        WifiManager wm = wifi(ctx);
        if (wm == null) return errorBundle(ctx, "Сервис Wi-Fi недоступен");

        String ssid = WifiNetworks.stripQuotes(rawSsid);
        if (!wm.isWifiEnabled()) {
            try { wm.setWifiEnabled(true); } catch (Throwable ignored) { }
        }

        if (netId >= 0 && (password == null || password.isEmpty())) {
            try {
                boolean enabled = wm.enableNetwork(netId, true);
                boolean reconnected = wm.reconnect();
                Bundle b = list(ctx);
                b.putBoolean("ok", enabled || reconnected);
                if (!enabled && !reconnected) {
                    b.putString("error", "Не удалось подключиться к сохранённой сети");
                }
                return b;
            } catch (Throwable t) {
                Log.w(TAG, "wifi: connect saved: " + t);
                return errorBundle(ctx, "Ошибка подключения: " + t.getMessage());
            }
        }

        if (ssid.isEmpty()) return errorBundle(ctx, "Не указано имя сети");
        if (WifiNetworks.isEap(caps)) {
            return errorBundle(ctx, "Корпоративные сети (802.1X) настраиваются в системных настройках");
        }

        boolean secured = WifiNetworks.isSecured(caps) || (password != null && !password.isEmpty());
        if (secured && (password == null || password.isEmpty())) {
            return errorBundle(ctx, "Введите пароль");
        }

        try {
            removeExistingBySsid(wm, ssid);
            WifiConfiguration cfg = new WifiConfiguration();
            cfg.SSID = "\"" + ssid + "\"";
            if (!secured) {
                cfg.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
            } else if (WifiNetworks.isWep(caps)) {
                cfg.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.NONE);
                cfg.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.OPEN);
                cfg.allowedAuthAlgorithms.set(WifiConfiguration.AuthAlgorithm.SHARED);
                if (isHexWepKey(password)) cfg.wepKeys[0] = password;
                else cfg.wepKeys[0] = "\"" + password + "\"";
                cfg.wepTxKeyIndex = 0;
            } else {
                cfg.allowedKeyManagement.set(WifiConfiguration.KeyMgmt.WPA_PSK);
                if (password.matches("[0-9A-Fa-f]{64}")) cfg.preSharedKey = password;
                else cfg.preSharedKey = "\"" + password + "\"";
            }

            int addedId = wm.addNetwork(cfg);
            if (addedId == -1) {
                return errorBundle(ctx, "Не удалось сохранить параметры сети (проверьте длину пароля)");
            }
            wm.saveConfiguration();
            boolean ok = wm.enableNetwork(addedId, true);
            wm.reconnect();
            Bundle b = list(ctx);
            b.putBoolean("ok", ok);
            if (!ok) b.putString("error", "Сеть добавлена, но подключение не удалось");
            return b;
        } catch (Throwable t) {
            Log.w(TAG, "wifi: connect new: " + t);
            return errorBundle(ctx, "Ошибка подключения: " + t.getMessage());
        }
    }

    static Bundle forget(Context ctx, int netId, String rawSsid) {
        WifiManager wm = wifi(ctx);
        boolean ok = false;
        if (wm != null) {
            try {
                if (netId >= 0) ok = wm.removeNetwork(netId);
                String ssid = WifiNetworks.stripQuotes(rawSsid);
                if (!ssid.isEmpty()) ok = removeExistingBySsid(wm, ssid) || ok;
                if (ok) wm.saveConfiguration();
            } catch (Throwable t) {
                Log.w(TAG, "wifi: forget: " + t);
            }
        }
        Bundle b = list(ctx);
        b.putBoolean("ok", ok);
        return b;
    }

    private static boolean removeExistingBySsid(WifiManager wm, String ssid) {
        boolean removed = false;
        List<WifiConfiguration> configs = wm.getConfiguredNetworks();
        if (configs == null) return false;
        for (WifiConfiguration c : configs) {
            if (c != null && ssid.equals(WifiNetworks.stripQuotes(c.SSID))) {
                if (wm.removeNetwork(c.networkId)) removed = true;
            }
        }
        return removed;
    }

    private static boolean isHexWepKey(String key) {
        int len = key.length();
        return (len == 10 || len == 26 || len == 58) && key.matches("[0-9A-Fa-f]+");
    }

    private static boolean hasWifiTransport(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network active = cm.getActiveNetwork();
            if (active != null) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(active);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return true;
            }
            for (Network n : cm.getAllNetworks()) {
                NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                if (nc != null && nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return true;
            }
        } catch (Throwable ignored) { }
        return false;
    }

    private static int safeState(WifiManager wm) {
        try { return wm.getWifiState(); }
        catch (Throwable ignored) { return WifiManager.WIFI_STATE_UNKNOWN; }
    }

    private static WifiManager wifi(Context ctx) {
        return (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
    }

    private static Bundle errorBundle(Context ctx, String msg) {
        Bundle b = list(ctx);
        b.putBoolean("ok", false);
        b.putString("error", msg);
        return b;
    }

    private static void putEmptyList(Bundle b) {
        b.putStringArray("ssids", new String[0]);
        b.putIntArray("levels", new int[0]);
        b.putBooleanArray("secured", new boolean[0]);
        b.putBooleanArray("eap", new boolean[0]);
        b.putBooleanArray("saved", new boolean[0]);
        b.putBooleanArray("connected_flags", new boolean[0]);
        b.putIntArray("net_ids", new int[0]);
        b.putStringArray("caps", new String[0]);
    }
}
