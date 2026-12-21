package com.localdlna.server;

import android.content.Context;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class NetUtil {

    public static class Addr {
        public String ip;
        public String ifName;
        public String label;
        public NetworkInterface ni;
        public InetAddress inet;
    }

    /** Finds a private IPv4 on Wi-Fi / hotspot / ethernet. Never returns a public or cellular address. */
    public static Addr find(String pref) {
        List<Addr> list = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String n = ni.getName().toLowerCase(Locale.ROOT);
                if (n.startsWith("rmnet") || n.startsWith("ccmni") || n.startsWith("pdp") || n.startsWith("v4-")
                        || n.startsWith("tun") || n.startsWith("dummy") || n.startsWith("p2p") || n.startsWith("lo")) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) {
                        Addr r = new Addr();
                        r.ip = a.getHostAddress();
                        r.ifName = ni.getName();
                        r.ni = ni;
                        r.inet = a;
                        r.label = labelFor(n);
                        list.add(r);
                    }
                }
            }
        } catch (Exception ignored) { }
        if (list.isEmpty()) return null;
        String want = "wifi".equals(pref) ? "Wi-Fi" : "hotspot".equals(pref) ? "Hotspot" : null;
        if (want != null) {
            for (Addr a : list) if (a.label.equals(want)) return a;
        }
        for (String l : new String[]{"Wi-Fi", "Hotspot", "Ethernet", "USB tethering"}) {
            for (Addr a : list) if (a.label.equals(l)) return a;
        }
        return list.get(0);
    }

    private static String labelFor(String n) {
        if (n.startsWith("ap") || n.startsWith("swlan") || n.startsWith("softap")) return "Hotspot";
        if (n.startsWith("wlan")) return "Wi-Fi";
        if (n.startsWith("eth")) return "Ethernet";
        if (n.startsWith("rndis") || n.startsWith("usb")) return "USB tethering";
        return n;
    }

    /** Current Wi-Fi SSID or null if unknown (needs location permission on Android 8.1+). */
    @SuppressWarnings("deprecation")
    public static String currentSsid(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wm.getConnectionInfo();
            if (info == null) return null;
            String s = info.getSSID();
            if (s == null || s.equals("<unknown ssid>") || s.equals("0x")) return null;
            if (s.startsWith("\"") && s.endsWith("\"") && s.length() >= 2) s = s.substring(1, s.length() - 1);
            return s;
        } catch (Exception e) {
            return null;
        }
    }
}
