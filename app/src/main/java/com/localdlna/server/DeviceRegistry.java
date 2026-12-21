package com.localdlna.server;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;

/** Tracks every client that talked to the server, open streams, kicks and policy verdicts. */
public class DeviceRegistry {

    public static class Device {
        public final String ip;
        public volatile String userAgent = "", uaName = "", hostName = "", currentFile = "";
        public volatile long firstSeen, lastSeen;
        public final AtomicLong bytes = new AtomicLong();

        Device(String ip) { this.ip = ip; }
    }

    private final Prefs prefs;
    private final Map<String, Device> devices = new ConcurrentHashMap<>();
    private final Set<RangeStream> streams = Collections.newSetFromMap(new ConcurrentHashMap<RangeStream, Boolean>());
    private final Map<String, Long> kickedUntil = new ConcurrentHashMap<>();
    private final ExecutorService dns = Executors.newSingleThreadExecutor();
    public final AtomicLong totalBytes = new AtomicLong();

    public DeviceRegistry(Prefs prefs) { this.prefs = prefs; }

    public Device touch(String ip, String ua) {
        long now = System.currentTimeMillis();
        Device d = devices.get(ip);
        boolean fresh = false;
        if (d == null) {
            Device n = new Device(ip);
            n.firstSeen = now;
            Device prev = ((ConcurrentHashMap<String, Device>) devices).putIfAbsent(ip, n);
            d = prev != null ? prev : n;
            fresh = prev == null;
        }
        d.lastSeen = now;
        if (ua != null && !ua.isEmpty() && !ua.equals(d.userAgent)) {
            d.userAgent = ua;
            d.uaName = parseUa(ua);
        }
        if (fresh) {
            final Device dev = d;
            dns.execute(new Runnable() {
                @Override public void run() {
                    try {
                        String h = InetAddress.getByName(dev.ip).getCanonicalHostName();
                        if (h != null && !h.equals(dev.ip)) {
                            int dot = h.indexOf('.');
                            dev.hostName = dot > 0 ? h.substring(0, dot) : h;
                        }
                    } catch (Exception ignored) { }
                }
            });
        }
        return d;
    }

    private static String parseUa(String ua) {
        String s = ua.trim();
        int end = s.length();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '/' || c == ' ' || c == '(') { end = i; break; }
        }
        String n = s.substring(0, end);
        if (n.equalsIgnoreCase("Dalvik") || n.equalsIgnoreCase("okhttp")) return "Android app";
        return n.length() > 24 ? n.substring(0, 24) : n;
    }

    public String displayName(Device d) {
        String nick = prefs.nickname(d.ip);
        if (!nick.isEmpty()) return nick;
        if (!d.hostName.isEmpty()) return d.hostName;
        if (!d.uaName.isEmpty()) return d.uaName;
        return d.ip;
    }

    /** null = allowed, otherwise BLOCKED / PENDING / KICKED. */
    public String verdict(String ip) {
        if (prefs.isBlocked(ip)) return "BLOCKED";
        Long k = kickedUntil.get(ip);
        if (k != null) {
            if (k > System.currentTimeMillis()) return "KICKED";
            kickedUntil.remove(ip);
        }
        if (prefs.approveNew() && !prefs.isAllowed(ip)) return "PENDING";
        return null;
    }

    public String statusLabel(String ip) {
        String v = verdict(ip);
        if (v == null) return "Allowed";
        switch (v) {
            case "BLOCKED": return "Blocked";
            case "PENDING": return "Pending approval";
            default: return "Kicked (60s)";
        }
    }

    public void kick(String ip) {
        kickedUntil.put(ip, System.currentTimeMillis() + 60_000);
        for (RangeStream s : new ArrayList<>(streams)) {
            if (s.ip.equals(ip)) s.kill();
        }
    }

    public void clearKick(String ip) { kickedUntil.remove(ip); }

    public void register(RangeStream s) { streams.add(s); }
    public void unregister(RangeStream s) { streams.remove(s); }
    public int activeStreams() { return streams.size(); }

    public boolean hasStream(String ip) {
        for (RangeStream s : streams) if (s.ip.equals(ip)) return true;
        return false;
    }

    public List<Device> snapshot() {
        List<Device> l = new ArrayList<>(devices.values());
        Collections.sort(l, new Comparator<Device>() {
            @Override public int compare(Device a, Device b) { return Long.compare(b.lastSeen, a.lastSeen); }
        });
        return l;
    }

    public int activeDevices() {
        long now = System.currentTimeMillis();
        int n = 0;
        for (Device d : devices.values()) {
            if (now - d.lastSeen < 90_000 || hasStream(d.ip)) n++;
        }
        return n;
    }

    public int knownDevices() { return devices.size(); }
}
