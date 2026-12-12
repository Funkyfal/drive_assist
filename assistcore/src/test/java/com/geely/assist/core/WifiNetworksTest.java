package com.geely.assist.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.geely.assist.core.WifiNetworks.Item;
import com.geely.assist.core.WifiNetworks.RawScan;
import com.geely.assist.core.WifiNetworks.SavedNet;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class WifiNetworksTest {
    @Test public void stripQuotesAndUnknown() {
        assertEquals("HomeNet", WifiNetworks.stripQuotes("\"HomeNet\""));
        assertEquals("car", WifiNetworks.stripQuotes("car"));
        assertEquals("", WifiNetworks.stripQuotes("<unknown ssid>"));
        assertEquals("", WifiNetworks.stripQuotes(null));
    }

    @Test public void signalLevels() {
        assertEquals(4, WifiNetworks.signalLevel(-45));
        assertEquals(3, WifiNetworks.signalLevel(-60));
        assertEquals(2, WifiNetworks.signalLevel(-72));
        assertEquals(1, WifiNetworks.signalLevel(-80));
        assertEquals(0, WifiNetworks.signalLevel(-95));
        assertEquals(0, WifiNetworks.signalLevel(-127));
    }

    @Test public void securityClassification() {
        assertTrue(WifiNetworks.isSecured("[WPA2-PSK-CCMP][ESS]"));
        assertTrue(WifiNetworks.isSecured("[WEP][ESS]"));
        assertTrue(WifiNetworks.isSecured("[WPA2-EAP-CCMP][ESS]"));
        assertFalse(WifiNetworks.isSecured("[ESS]"));
        assertFalse(WifiNetworks.isSecured(""));

        assertTrue(WifiNetworks.isEap("[WPA2-EAP-CCMP][ESS]"));
        assertFalse(WifiNetworks.isEap("[WPA2-PSK-CCMP][ESS]"));
        assertTrue(WifiNetworks.isWep("[WEP]"));
        assertFalse(WifiNetworks.isWep("[WPA2-PSK-CCMP]"));
    }

    @Test public void formatLittleEndianIpv4() {
        int ip = (2 & 0xFF) << 24 | (10 & 0xFF) << 16 | (20 & 0xFF) << 8 | 172;
        assertEquals("172.20.10.2", WifiNetworks.formatIp(ip));
        assertEquals("", WifiNetworks.formatIp(0));
    }

    @Test public void deduplicatesAndSortsConnectedSavedThenSignal() {
        List<RawScan> scans = Arrays.asList(
                new RawScan("", -40, "[ESS]"),
                new RawScan("Guest", -48, "[ESS]"),
                new RawScan("Office", -70, "[WPA2-PSK-CCMP][ESS]"),
                new RawScan("Office", -52, "[WPA2-PSK-CCMP][ESS]"),
                new RawScan("Home", -65, "[WPA2-PSK-CCMP][ESS]"),
                new RawScan("CarAP", -72, "[WPA2-PSK-CCMP][ESS]")
        );
        List<SavedNet> saved = Arrays.asList(
                new SavedNet("\"Home\"", 3, true, false),
                new SavedNet("\"CarAP\"", 7, true, false)
        );

        List<Item> items = WifiNetworks.merge(scans, saved, "\"CarAP\"", -70, 7);
        assertEquals(4, items.size());

        // Connected first
        assertEquals("CarAP", items.get(0).ssid);
        assertTrue(items.get(0).connected);
        assertTrue(items.get(0).saved);
        assertEquals(7, items.get(0).networkId);

        // Saved next
        assertEquals("Home", items.get(1).ssid);
        assertFalse(items.get(1).connected);
        assertTrue(items.get(1).saved);
        assertEquals(3, items.get(1).networkId);

        // Unsaved sorted by strongest RSSI (Guest -48, then Office -52 deduplicated from -70/-52)
        assertEquals("Guest", items.get(2).ssid);
        assertFalse(items.get(2).secured);
        assertEquals("Office", items.get(3).ssid);
        assertEquals(-52, items.get(3).rssi);
        assertTrue(items.get(3).secured);
    }

    @Test public void includesConnectedNetworkWhenMissingFromScan() {
        List<Item> items = WifiNetworks.merge(
                Collections.<RawScan>emptyList(),
                Collections.singletonList(new SavedNet("\"iPhone\"", 12, true, false)),
                "\"iPhone\"", -54, 12);
        assertEquals(1, items.size());
        assertEquals("iPhone", items.get(0).ssid);
        assertTrue(items.get(0).connected);
        assertEquals(4, items.get(0).level);
    }
}
