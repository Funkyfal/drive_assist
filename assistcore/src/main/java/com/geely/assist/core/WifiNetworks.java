package com.geely.assist.core;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java Wi-Fi list merging, sorting, security classification, and formatting
 * shared between modehelper and assistapp and tested on the desktop JVM.
 */
public final class WifiNetworks {
    private WifiNetworks() { }

    /** Raw scan entry extracted from Android ScanResult. */
    public static final class RawScan {
        public final String ssid;
        public final int rssi;
        public final String capabilities;

        public RawScan(String ssid, int rssi, String capabilities) {
            this.ssid = ssid;
            this.rssi = rssi;
            this.capabilities = capabilities == null ? "" : capabilities;
        }
    }

    /** Saved network entry extracted from Android WifiConfiguration. */
    public static final class SavedNet {
        public final String ssid;
        public final int networkId;
        public final boolean secured;
        public final boolean eap;

        public SavedNet(String ssid, int networkId, boolean secured, boolean eap) {
            this.ssid = ssid;
            this.networkId = networkId;
            this.secured = secured;
            this.eap = eap;
        }
    }

    /** Deduplicated and sorted network entry for UI display. */
    public static final class Item {
        public final String ssid;
        public final int rssi;
        public final int level;
        public final boolean secured;
        public final boolean eap;
        public final boolean saved;
        public final boolean connected;
        public final int networkId;
        public final String capabilities;

        public Item(String ssid, int rssi, int level, boolean secured, boolean eap,
                    boolean saved, boolean connected, int networkId, String capabilities) {
            this.ssid = ssid;
            this.rssi = rssi;
            this.level = level;
            this.secured = secured;
            this.eap = eap;
            this.saved = saved;
            this.connected = connected;
            this.networkId = networkId;
            this.capabilities = capabilities == null ? "" : capabilities;
        }
    }

    /** Strips surrounding quotes from WifiInfo/WifiConfiguration SSIDs; empty for unknown. */
    public static String stripQuotes(String ssid) {
        if (ssid == null) return "";
        String s = ssid.trim();
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            s = s.substring(1, s.length() - 1);
        }
        if ("<unknown ssid>".equalsIgnoreCase(s)) return "";
        return s;
    }

    /** Signal bars 0..4 from RSSI in dBm. */
    public static int signalLevel(int rssi) {
        if (rssi <= -120 || rssi >= 0) return 0;
        if (rssi >= -55) return 4;
        if (rssi >= -67) return 3;
        if (rssi >= -75) return 2;
        if (rssi >= -85) return 1;
        return 0;
    }

    /** True when the network requires authentication (WPA/WEP/PSK/EAP/SAE). */
    public static boolean isSecured(String capabilities) {
        if (capabilities == null || capabilities.isEmpty()) return false;
        String u = capabilities.toUpperCase(Locale.US);
        return u.contains("WPA") || u.contains("WEP") || u.contains("PSK")
                || u.contains("EAP") || u.contains("SAE");
    }

    /** True when the network uses 802.1X / EAP enterprise authentication. */
    public static boolean isEap(String capabilities) {
        if (capabilities == null || capabilities.isEmpty()) return false;
        return capabilities.toUpperCase(Locale.US).contains("EAP");
    }

    /** True when the network uses WEP. */
    public static boolean isWep(String capabilities) {
        if (capabilities == null || capabilities.isEmpty()) return false;
        return capabilities.toUpperCase(Locale.US).contains("WEP");
    }

    /** Formats Android WifiInfo.getIpAddress() little-endian IPv4 int, or "" if 0. */
    public static String formatIp(int ipAddress) {
        if (ipAddress == 0) return "";
        return (ipAddress & 0xFF) + "."
                + ((ipAddress >> 8) & 0xFF) + "."
                + ((ipAddress >> 16) & 0xFF) + "."
                + ((ipAddress >> 24) & 0xFF);
    }

    /**
     * Merges visible scans, saved configs, and the currently connected network:
     * deduplicates by SSID keeping the strongest signal, and sorts connected first,
     * then saved, then by signal strength descending.
     */
    public static List<Item> merge(List<RawScan> scans, List<SavedNet> saved,
                                   String connectedSsid, int connectedRssi, int connectedNetId) {
        Map<String, SavedNet> savedBySsid = new LinkedHashMap<>();
        if (saved != null) {
            for (SavedNet s : saved) {
                String name = stripQuotes(s.ssid);
                if (!name.isEmpty() && !savedBySsid.containsKey(name)) {
                    savedBySsid.put(name, s);
                }
            }
        }

        String active = stripQuotes(connectedSsid);
        Map<String, RawScan> bestScan = new LinkedHashMap<>();
        if (scans != null) {
            for (RawScan r : scans) {
                String name = stripQuotes(r.ssid);
                if (name.isEmpty()) continue;
                RawScan prev = bestScan.get(name);
                if (prev == null || r.rssi > prev.rssi) {
                    bestScan.put(name, new RawScan(name, r.rssi, r.capabilities));
                }
            }
        }

        List<Item> out = new ArrayList<>();
        for (RawScan r : bestScan.values()) {
            SavedNet s = savedBySsid.get(r.ssid);
            boolean isConnected = !active.isEmpty() && active.equals(r.ssid);
            boolean isSaved = s != null || isConnected;
            int netId = s != null ? s.networkId : (isConnected ? connectedNetId : -1);
            int rssi = isConnected && connectedRssi < 0 && connectedRssi > -120
                    ? Math.max(r.rssi, connectedRssi) : r.rssi;
            boolean secured = isSecured(r.capabilities) || (s != null && s.secured);
            boolean eap = isEap(r.capabilities) || (s != null && s.eap);
            out.add(new Item(r.ssid, rssi, signalLevel(rssi), secured, eap,
                    isSaved, isConnected, netId, r.capabilities));
        }

        if (!active.isEmpty() && !bestScan.containsKey(active)) {
            SavedNet s = savedBySsid.get(active);
            int netId = connectedNetId >= 0 ? connectedNetId : (s != null ? s.networkId : -1);
            boolean secured = s != null && s.secured;
            boolean eap = s != null && s.eap;
            out.add(new Item(active, connectedRssi, signalLevel(connectedRssi),
                    secured, eap, true, true, netId, ""));
        }

        Collections.sort(out, new Comparator<Item>() {
            @Override public int compare(Item a, Item b) {
                if (a.connected != b.connected) return a.connected ? -1 : 1;
                if (a.saved != b.saved) return a.saved ? -1 : 1;
                int byRssi = Integer.compare(b.rssi, a.rssi);
                if (byRssi != 0) return byRssi;
                return a.ssid.compareToIgnoreCase(b.ssid);
            }
        });
        return out;
    }
}
