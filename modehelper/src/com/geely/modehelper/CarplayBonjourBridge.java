package com.geely.modehelper;

import android.bluetooth.BluetoothAdapter;
import android.content.Context;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.SystemClock;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.net.NetworkInterface;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Enumeration;
import java.util.Locale;

/**
 * Bridges Bonjour/mDNS for Wireless CarPlay on ap0 without modifying /system:
 *
 * 1. Android's mdnsd (NsdManager.registerService) does NOT advertise _airplay._tcp. on
 *    tethered ap0 (verified via dns-sd on Mac). So we run a lightweight RFC-6762 mDNS
 *    responder directly on UDP 224.0.0.251:5353 bound to ap0, advertising
 *    "GEELY EX2._airplay._tcp.local." -> ap0 IPv4/IPv6 : 7000 with CarplayMonitor's
 *    exact TXT attributes.
 * 2. Uses NsdManager.discoverServices("_carplay-ctrl._tcp.") to find the iPhone on ap0
 *    and sends CarplayMonitor's exact HTTP GET /ctrl-int/1/connect + AirPlay-Receiver-Device-ID.
 */
final class CarplayBonjourBridge {
    private static final String TAG = CarMode.TAG;
    private static final String TYPE_CARPLAY_CTRL = "_carplay-ctrl._tcp.";
    private static final int AIRPLAY_PORT = 7000;
    private static final int MDNS_PORT = 5353;
    private static final String MDNS_GROUP = "224.0.0.251";

    private static NsdManager nsd;
    private static NsdManager.DiscoveryListener discListener;
    private static volatile String activeDeviceId = "00:0D:F5:14:48:09";
    private static volatile boolean mdnsRunning = false;
    private static volatile MulticastSocket mdnsSocket = null;
    private static volatile byte[] mdnsPacket = null;

    private CarplayBonjourBridge() { }

    static synchronized void start(Context ctx) {
        stop();
        final Context app = ctx.getApplicationContext();
        nsd = (NsdManager) app.getSystemService(Context.NSD_SERVICE);
        if (nsd == null) {
            Log.w(TAG, "cp_bonjour: NsdManager is null");
            return;
        }

        new Thread(() -> {
            boolean ready = waitForAp0Port7000(15_000L);
            Log.i(TAG, "cp_bonjour: waitForAp0Port7000 -> " + ready);
            if (!ready || nsd == null) return;
            String deviceId = readDeviceId();
            activeDeviceId = deviceId;
            startMdnsResponderOnAp0(deviceId);
            // Wait ~2.5s so iAP2 AuthenticationSucceeded + SendWiFiInfo finish before /ctrl-int/1/connect!
            try { Thread.sleep(2500L); } catch (InterruptedException ignored) { return; }
            startCtrlDiscovery();
        }, "cp-bonjour-init").start();
    }

    private static void startMdnsResponderOnAp0(String deviceId) {
        try {
            NetworkInterface ap0 = NetworkInterface.getByName("ap0");
            if (ap0 == null) {
                Log.w(TAG, "cp_bonjour: ap0 interface not found for mDNS");
                return;
            }
            Inet4Address ipv4 = null;
            Inet6Address ipv6 = null;
            Enumeration<InetAddress> addrs = ap0.getInetAddresses();
            while (addrs.hasMoreElements()) {
                InetAddress a = addrs.nextElement();
                if (a instanceof Inet4Address && ipv4 == null) ipv4 = (Inet4Address) a;
                else if (a instanceof Inet6Address && a.isLinkLocalAddress() && ipv6 == null) ipv6 = (Inet6Address) a;
            }
            if (ipv4 == null) {
                Log.w(TAG, "cp_bonjour: ap0 has no IPv4 address");
                return;
            }

            final byte[] pkt = buildAirplayMdnsResponse(deviceId, ipv4, ipv6);
            mdnsPacket = pkt;

            final MulticastSocket sock = new MulticastSocket(MDNS_PORT);
            sock.setReuseAddress(true);
            sock.setTimeToLive(255);
            sock.setNetworkInterface(ap0);
            final InetAddress group = InetAddress.getByName(MDNS_GROUP);
            sock.joinGroup(new InetSocketAddress(group, MDNS_PORT), ap0);
            mdnsSocket = sock;
            mdnsRunning = true;

            Log.i(TAG, "cp_bonjour: mDNS responder started on ap0 ip=" + ipv4.getHostAddress()
                    + (ipv6 != null ? " ipv6=" + ipv6.getHostAddress() : "")
                    + " deviceid=" + deviceId + " pktLen=" + pkt.length);

            // Initial unsolicited announcements so iPhone caches _airplay._tcp.local. immediately.
            sendMdnsAnnouncement();
            new Thread(() -> {
                for (int i = 0; i < 3 && mdnsRunning; i++) {
                    try { Thread.sleep(500L); } catch (InterruptedException e) { break; }
                    sendMdnsAnnouncement();
                }
            }, "cp-mdns-announce").start();

            // Listen for mDNS queries on ap0 and answer them immediately.
            new Thread(() -> {
                byte[] rx = new byte[1500];
                long lastReplyMs = 0L;
                while (mdnsRunning) {
                    try {
                        DatagramPacket dp = new DatagramPacket(rx, rx.length);
                        sock.receive(dp);
                        int len = dp.getLength();
                        if (len < 12) continue;
                        // QR bit (0x80 in byte 2) == 0 means DNS query.
                        if ((rx[2] & 0x80) == 0) {
                            long now = SystemClock.elapsedRealtime();
                            if (now - lastReplyMs >= 200L) {
                                lastReplyMs = now;
                                sendMdnsAnnouncement();
                            }
                        }
                    } catch (Throwable t) {
                        if (mdnsRunning) {
                            Log.w(TAG, "cp_bonjour: mDNS receive loop ended: " + t);
                        }
                        break;
                    }
                }
            }, "cp-mdns-rx").start();
        } catch (Throwable t) {
            Log.w(TAG, "cp_bonjour: startMdnsResponderOnAp0 failed: " + t);
        }
    }

    private static void sendMdnsAnnouncement() {
        MulticastSocket sock = mdnsSocket;
        byte[] pkt = mdnsPacket;
        if (sock == null || pkt == null || !mdnsRunning) return;
        try {
            InetAddress group = InetAddress.getByName(MDNS_GROUP);
            sock.send(new DatagramPacket(pkt, pkt.length, group, MDNS_PORT));
        } catch (Throwable t) {
            Log.w(TAG, "cp_bonjour: sendMdnsAnnouncement failed: " + t);
        }
    }

    private static synchronized void startCtrlDiscovery() {
        if (nsd == null || discListener != null) return;
        discListener = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String regType) {
                Log.i(TAG, "cp_bonjour: discovery started for " + regType);
            }
            @Override public void onStartDiscoveryFailed(String serviceType, int err) {
                Log.w(TAG, "cp_bonjour: startDiscovery failed err=" + err);
            }
            @Override public void onStopDiscoveryFailed(String serviceType, int err) {
                Log.w(TAG, "cp_bonjour: stopDiscovery failed err=" + err);
            }
            @Override public void onDiscoveryStopped(String serviceType) {
                Log.i(TAG, "cp_bonjour: discovery stopped");
            }
            @Override public void onServiceLost(NsdServiceInfo service) {
                Log.i(TAG, "cp_bonjour: lost " + service.getServiceName());
            }
            @Override public void onServiceFound(NsdServiceInfo service) {
                Log.i(TAG, "cp_bonjour: found " + service.getServiceName() + " type=" + service.getServiceType());
                NsdManager mgr = nsd;
                if (mgr == null) return;
                try {
                    mgr.resolveService(service, new NsdManager.ResolveListener() {
                        @Override public void onResolveFailed(NsdServiceInfo s, int err) {
                            Log.w(TAG, "cp_bonjour: resolve failed " + s.getServiceName() + " err=" + err);
                        }
                        @Override public void onServiceResolved(NsdServiceInfo s) {
                            InetAddress host = s.getHost();
                            int port = s.getPort();
                            Log.i(TAG, "cp_bonjour: resolved " + s.getServiceName()
                                    + " -> " + (host != null ? host.getHostAddress() : "null")
                                    + ":" + port + " attrs=" + s.getAttributes());
                            if (host != null && port > 0) {
                                sendMdnsAnnouncement();
                                sendConnectCommandAsync(host, port);
                            }
                        }
                    });
                } catch (Throwable t) {
                    Log.w(TAG, "cp_bonjour: resolveService threw: " + t);
                }
            }
        };
        try {
            nsd.discoverServices(TYPE_CARPLAY_CTRL, NsdManager.PROTOCOL_DNS_SD, discListener);
        } catch (Throwable t) {
            Log.w(TAG, "cp_bonjour: discoverServices failed: " + t);
            discListener = null;
        }
    }

    static synchronized void stopDiscoveryOnly() {
        NsdManager mgr = nsd;
        if (mgr != null && discListener != null) {
            try { mgr.stopServiceDiscovery(discListener); } catch (Throwable ignored) { }
            discListener = null;
        }
    }

    static synchronized void stop() {
        mdnsRunning = false;
        MulticastSocket sock = mdnsSocket;
        mdnsSocket = null;
        if (sock != null) {
            try { sock.close(); } catch (Throwable ignored) { }
        }
        stopDiscoveryOnly();
    }

    private static void sendConnectCommandAsync(InetAddress host, int port) {
        final String devId = activeDeviceId;
        final long devIdNum = macToUint64(devId);
        new Thread(() -> {
            Socket sock = null;
            try {
                InetAddress target = host;
                if (target instanceof Inet6Address && target.isLinkLocalAddress()) {
                    NetworkInterface ap0 = NetworkInterface.getByName("ap0");
                    if (ap0 != null) {
                        target = Inet6Address.getByAddress(null, target.getAddress(), ap0);
                    }
                }
                sock = new Socket();
                sock.connect(new InetSocketAddress(target, port), 4000);
                sock.setSoTimeout(4000);
                String hostHdr = (target instanceof Inet6Address)
                        ? ("[" + host.getHostAddress() + "]:" + port)
                        : (host.getHostAddress() + ":" + port);
                String req = "GET /ctrl-int/1/connect HTTP/1.1\r\n"
                        + "Host: " + hostHdr + "\r\n"
                        + "User-Agent: AirPlay/480.7.1\r\n"
                        + "AirPlay-Receiver-Device-ID: " + Long.toUnsignedString(devIdNum) + "\r\n"
                        + "\r\n";
                OutputStream out = sock.getOutputStream();
                out.write(req.getBytes(StandardCharsets.US_ASCII));
                out.flush();

                InputStream in = sock.getInputStream();
                byte[] buf = new byte[512];
                int n = in.read(buf);
                String resp = n > 0
                        ? new String(buf, 0, n, StandardCharsets.US_ASCII).replace("\r\n", " | ")
                        : "(empty)";
                Log.i(TAG, "cp_bonjour: GET /ctrl-int/1/connect to " + hostHdr
                        + " (devId=" + devId + "/" + Long.toUnsignedString(devIdNum) + ") -> " + resp);
                // Re-announce _airplay._tcp.local. immediately after 200 OK; stop only
                // _carplay-ctrl._tcp. discovery after 10s while keeping mDNS responder alive
                // until CarplayBonjourBridge.stop() is called explicitly.
                sendMdnsAnnouncement();
                if (resp.contains("200 OK")) {
                    new Thread(() -> {
                        try { Thread.sleep(10_000L); } catch (InterruptedException ignored) { return; }
                        stopDiscoveryOnly();
                    }, "cp-bonjour-stop-disc").start();
                }
            } catch (Throwable t) {
                Log.w(TAG, "cp_bonjour: GET /ctrl-int/1/connect failed: " + t);
            } finally {
                if (sock != null) {
                    try { sock.close(); } catch (Throwable ignored) { }
                }
            }
        }, "cp-ctrl-http").start();
    }

    private static byte[] buildAirplayMdnsResponse(String deviceId, Inet4Address ipv4, Inet6Address ipv6) {
        String[] svcType = new String[] { "_airplay", "_tcp", "local" };
        String[] svcInst = new String[] { "GEELY EX2", "_airplay", "_tcp", "local" };
        String[] hostName = new String[] { "geely-carplay", "local" };
        int anCount = ipv6 != null ? 5 : 4;

        ByteArrayOutputStream out = new ByteArrayOutputStream(512);
        // DNS Header: ID=0, Flags=0x8400 (Response + Authoritative), QD=0, AN=anCount, NS=0, AR=0
        writeU16(out, 0);
        writeU16(out, 0x8400);
        writeU16(out, 0);
        writeU16(out, anCount);
        writeU16(out, 0);
        writeU16(out, 0);

        // 1. PTR: _airplay._tcp.local. -> GEELY EX2._airplay._tcp.local.
        ByteArrayOutputStream ptrData = new ByteArrayOutputStream();
        writeName(ptrData, svcInst);
        writeRecord(out, svcType, 12, 0x0001, 120, ptrData.toByteArray());

        // 2. SRV: GEELY EX2._airplay._tcp.local. -> geely-carplay.local.:7000
        ByteArrayOutputStream srvData = new ByteArrayOutputStream();
        writeU16(srvData, 0); // priority
        writeU16(srvData, 0); // weight
        writeU16(srvData, AIRPLAY_PORT);
        writeName(srvData, hostName);
        writeRecord(out, svcInst, 33, 0x8001, 120, srvData.toByteArray());

        // 3. TXT: GEELY EX2._airplay._tcp.local.
        ByteArrayOutputStream txtData = new ByteArrayOutputStream();
        String[] attrs = new String[] {
                "deviceid=" + deviceId,
                "features=0x04040280,0x61",
                "fv=2.0.0",
                "flags=0x4",
                "model=AirPlayGeneric1,1",
                "pi=11223344-5566-7788-99aa-ea8fc420dae4",
                "srcvers=480.7.1"
        };
        for (String a : attrs) {
            byte[] b = a.getBytes(StandardCharsets.UTF_8);
            txtData.write(b.length);
            txtData.write(b, 0, b.length);
        }
        writeRecord(out, svcInst, 16, 0x8001, 120, txtData.toByteArray());

        // 4. A: geely-carplay.local. -> ap0 IPv4
        writeRecord(out, hostName, 1, 0x8001, 120, ipv4.getAddress());

        // 5. AAAA: geely-carplay.local. -> ap0 IPv6 link-local (if present)
        if (ipv6 != null) {
            writeRecord(out, hostName, 28, 0x8001, 120, ipv6.getAddress());
        }
        return out.toByteArray();
    }

    private static void writeRecord(ByteArrayOutputStream out, String[] name, int type, int cls, int ttl, byte[] rdata) {
        writeName(out, name);
        writeU16(out, type);
        writeU16(out, cls);
        out.write((ttl >>> 24) & 0xFF);
        out.write((ttl >>> 16) & 0xFF);
        out.write((ttl >>> 8) & 0xFF);
        out.write(ttl & 0xFF);
        writeU16(out, rdata.length);
        out.write(rdata, 0, rdata.length);
    }

    private static void writeName(ByteArrayOutputStream out, String[] labels) {
        for (String l : labels) {
            byte[] b = l.getBytes(StandardCharsets.UTF_8);
            out.write(b.length);
            out.write(b, 0, b.length);
        }
        out.write(0);
    }

    private static void writeU16(ByteArrayOutputStream out, int v) {
        out.write((v >>> 8) & 0xFF);
        out.write(v & 0xFF);
    }

    private static long macToUint64(String mac) {
        if (mac == null) return 0L;
        long v = 0L;
        for (int i = 0; i < mac.length(); i++) {
            int d = Character.digit(mac.charAt(i), 16);
            if (d >= 0) v = (v << 4) | d;
        }
        return v;
    }

    private static boolean waitForAp0Port7000(long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            String apIp = findAp0Ipv4();
            if (apIp != null) {
                Socket s = null;
                try {
                    s = new Socket();
                    s.connect(new InetSocketAddress(apIp, AIRPLAY_PORT), 600);
                    Log.i(TAG, "cp_bonjour: AirPlay REACHABLE on ap0 " + apIp + ":7000!");
                    return true;
                } catch (Throwable ignored) {
                } finally {
                    if (s != null) try { s.close(); } catch (Throwable ignored) { }
                }
            }
            try { Thread.sleep(400L); } catch (InterruptedException e) { return false; }
        }
        Log.w(TAG, "cp_bonjour: timed out waiting for ap0:7000");
        return false;
    }

    private static String findAp0Ipv4() {
        try {
            NetworkInterface ni = NetworkInterface.getByName("ap0");
            if (ni != null) {
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a instanceof Inet4Address) {
                        return a.getHostAddress();
                    }
                }
            }
        } catch (Throwable ignored) { }
        return null;
    }

    private static String readDeviceId() {
        for (String ifName : new String[] { "ap0", "wlan0" }) {
            try {
                NetworkInterface ni = NetworkInterface.getByName(ifName);
                if (ni == null) continue;
                byte[] mac = ni.getHardwareAddress();
                if (mac != null && mac.length == 6) {
                    return String.format(Locale.US, "%02X:%02X:%02X:%02X:%02X:%02X",
                            mac[0], mac[1], mac[2], mac[3], mac[4], mac[5]);
                }
            } catch (Throwable ignored) { }
        }
        try {
            BluetoothAdapter bt = BluetoothAdapter.getDefaultAdapter();
            if (bt != null && bt.getAddress() != null) return bt.getAddress().toUpperCase(Locale.US);
        } catch (Throwable ignored) { }
        return "00:0D:F5:14:48:09";
    }
}
