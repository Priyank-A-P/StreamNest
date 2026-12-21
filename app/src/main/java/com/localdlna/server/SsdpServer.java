package com.localdlna.server;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.MulticastSocket;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** Minimal SSDP: answers M-SEARCH and announces ssdp:alive / ssdp:byebye for a MediaServer:1 device. */
public class SsdpServer {
    private static final String GROUP = "239.255.255.250";
    private static final int PORT = 1900;

    private final NetUtil.Addr addr;
    private final String uuid, location, serverHeader;
    private MulticastSocket socket;
    private Thread rx;
    private ScheduledExecutorService alive;
    private volatile boolean running;

    public SsdpServer(NetUtil.Addr addr, String uuid, String location, String serverHeader) {
        this.addr = addr;
        this.uuid = uuid;
        this.location = location;
        this.serverHeader = serverHeader;
    }

    private String[] types() {
        return new String[]{
                "upnp:rootdevice",
                "uuid:" + uuid,
                "urn:schemas-upnp-org:device:MediaServer:1",
                "urn:schemas-upnp-org:service:ContentDirectory:1",
                "urn:schemas-upnp-org:service:ConnectionManager:1"};
    }

    private String usn(String nt) {
        return nt.equals("uuid:" + uuid) ? nt : "uuid:" + uuid + "::" + nt;
    }

    public void start() throws IOException {
        socket = new MulticastSocket(null);
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(PORT));
        socket.setTimeToLive(4);
        socket.setNetworkInterface(addr.ni);
        socket.joinGroup(new InetSocketAddress(InetAddress.getByName(GROUP), PORT), addr.ni);
        running = true;
        rx = new Thread(new Runnable() {
            @Override public void run() { loop(); }
        }, "ssdp-rx");
        rx.setDaemon(true);
        rx.start();
        alive = Executors.newSingleThreadScheduledExecutor();
        alive.scheduleWithFixedDelay(new Runnable() {
            @Override public void run() {
                sendSsdpNotify("ssdp:alive");
                try { Thread.sleep(300); } catch (InterruptedException ignored) { }
                sendSsdpNotify("ssdp:alive");
            }
        }, 0, 30, TimeUnit.SECONDS);
    }

    public void stop() {
        running = false;
        if (alive != null) alive.shutdownNow();
        try { sendSsdpNotify("ssdp:byebye"); } catch (Exception ignored) { }
        try {
            if (socket != null) {
                try { socket.leaveGroup(new InetSocketAddress(InetAddress.getByName(GROUP), PORT), addr.ni); } catch (Exception ignored) { }
                socket.close();
            }
        } catch (Exception ignored) { }
    }

    private void loop() {
        byte[] buf = new byte[2048];
        while (running) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                socket.receive(p);
                String s = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                if (!s.regionMatches(true, 0, "M-SEARCH", 0, 8)) continue;
                if (p.getAddress().getHostAddress().equals(addr.ip)) continue;
                String st = header(s, "ST");
                if (st == null) continue;
                for (String nt : types()) {
                    if (st.equals("ssdp:all") || st.equalsIgnoreCase(nt)) {
                        reply(p, nt);
                    }
                }
            } catch (IOException e) {
                if (!running) return;
            } catch (Exception ignored) { }
        }
    }

    private static String header(String msg, String name) {
        for (String line : msg.split("\r\n")) {
            int i = line.indexOf(':');
            if (i > 0 && line.substring(0, i).trim().equalsIgnoreCase(name)) return line.substring(i + 1).trim();
        }
        return null;
    }

    private void reply(DatagramPacket req, String nt) throws IOException {
        String m = "HTTP/1.1 200 OK\r\n"
                + "CACHE-CONTROL: max-age=1800\r\n"
                + "EXT:\r\n"
                + "LOCATION: " + location + "\r\n"
                + "SERVER: " + serverHeader + "\r\n"
                + "ST: " + nt + "\r\n"
                + "USN: " + usn(nt) + "\r\n\r\n";
        byte[] b = m.getBytes(StandardCharsets.UTF_8);
        socket.send(new DatagramPacket(b, b.length, req.getAddress(), req.getPort()));
    }

    private void sendSsdpNotify(String nts) {
        try {
            for (String nt : types()) {
                StringBuilder m = new StringBuilder("NOTIFY * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n");
                if (nts.equals("ssdp:alive")) {
                    m.append("CACHE-CONTROL: max-age=1800\r\nLOCATION: ").append(location).append("\r\n");
                }
                m.append("NT: ").append(nt).append("\r\nNTS: ").append(nts).append("\r\n");
                if (nts.equals("ssdp:alive")) m.append("SERVER: ").append(serverHeader).append("\r\n");
                m.append("USN: ").append(usn(nt)).append("\r\n\r\n");
                byte[] b = m.toString().getBytes(StandardCharsets.UTF_8);
                socket.send(new DatagramPacket(b, b.length, InetAddress.getByName(GROUP), PORT));
            }
        } catch (Exception ignored) { }
    }
}
