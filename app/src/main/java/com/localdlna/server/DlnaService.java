package com.localdlna.server;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import fi.iki.elonen.NanoHTTPD;

/** Foreground service that owns the HTTP server, SSDP announcer and the Wi-Fi / CPU locks. */
public class DlnaService extends Service implements DlnaHttpServer.Listener {
    public static final String ACTION_START = "com.localdlna.server.START";
    public static final String ACTION_STOP = "com.localdlna.server.STOP";
    public static final String ACTION_RESTART = "com.localdlna.server.RESTART";
    public static final String ACTION_BLOCK = "com.localdlna.server.BLOCK";
    public static final String EXTRA_IP = "ip";

    private ServerState st;
    private Prefs prefs;
    private final ExecutorService control = Executors.newSingleThreadExecutor();
    private ScheduledExecutorService watchdog;
    private DlnaHttpServer http;
    private SsdpServer ssdp;
    private NetUtil.Addr addr;
    private WifiManager.MulticastLock mlock;
    private WifiManager.WifiLock wlock;
    private PowerManager.WakeLock wake;
    private final Map<String, Long> lastAlert = new ConcurrentHashMap<>();

    @Override
    public void onCreate() {
        super.onCreate();
        st = ServerState.get(this);
        prefs = st.prefs;
        Notifier.createChannels(this);
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent == null ? null : intent.getAction();
        if (a == null) {
            stopSelf();
            return START_NOT_STICKY;
        }
        switch (a) {
            case ACTION_START:
                foreground(Notifier.status(this, false, "Starting…"));
                control.execute(new Runnable() { @Override public void run() { doStart(); } });
                break;
            case ACTION_RESTART:
                foreground(Notifier.status(this, true, "Restarting…"));
                control.execute(new Runnable() {
                    @Override public void run() {
                        teardown();
                        doStart();
                    }
                });
                break;
            case ACTION_STOP:
                foreground(Notifier.status(this, true, "Stopping…"));
                control.execute(new Runnable() { @Override public void run() { doStop("Stopped"); } });
                break;
            case ACTION_BLOCK:
                String ip = intent.getStringExtra(EXTRA_IP);
                if (ip != null) {
                    prefs.block(ip);
                    st.registry.kick(ip);
                    ((NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE)).cancel(Notifier.alertId(ip));
                }
                if (!st.running && !st.starting) stopSelf();
                break;
        }
        return START_NOT_STICKY;
    }

    private void foreground(Notification n) {
        startForeground(Notifier.ID_STATUS, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
    }

    // ---------------- start / stop ----------------

    private void doStart() {
        if (st.running) {
            Notifier.update(this, Notifier.status(this, true, st.url()));
            return;
        }
        st.starting = true;
        st.error = "";
        addr = NetUtil.find(prefs.iface());
        if (addr == null) { fail("No Wi-Fi or hotspot network found. Connect to Wi-Fi or turn on your hotspot."); return; }
        if (prefs.guard() && "Wi-Fi".equals(addr.label)) {
            String ssid = NetUtil.currentSsid(this);
            if (ssid == null || !prefs.trusted().contains(ssid)) {
                fail("Untrusted Wi-Fi" + (ssid == null ? "" : " (" + ssid + ")") + ". Trust it in Settings or turn the guard off.");
                return;
            }
        }
        acquireLocks();
        int port = prefs.port();
        String name = prefs.serverName();
        try {
            http = new DlnaHttpServer(this, st, addr.ip, port, prefs.uuid(), name, this);
            http.start(NanoHTTPD.SOCKET_READ_TIMEOUT, true);
        } catch (IOException e) {
            http = null;
            fail("Could not open port " + port + " (" + e.getMessage() + "). Pick another port in Settings.");
            return;
        }
        String location = "http://" + addr.ip + ":" + port + "/description.xml";
        try {
            ssdp = new SsdpServer(addr, prefs.uuid(), location, DlnaHttpServer.SERVER_HEADER);
            ssdp.start();
        } catch (Exception e) {
            if (ssdp != null) ssdp.stop();
            ssdp = null;
            st.error = "Auto-discovery unavailable. In your player add the server manually: http://" + addr.ip + ":" + port;
        }
        st.ip = addr.ip;
        st.port = port;
        st.ifaceLabel = addr.label;
        st.ifName = addr.ifName;
        st.name = name;
        st.startedAt = System.currentTimeMillis();
        st.running = true;
        st.starting = false;
        Notifier.update(this, Notifier.status(this, true, st.url() + " · " + addr.label));
        startWatchdog();
        st.indexer.scan(this); // scan once per start, no continuous background scanning
    }

    private void fail(String msg) {
        st.error = msg;
        st.starting = false;
        st.running = false;
        teardown();
        finishStopped(msg);
    }

    private void doStop(String text) {
        teardown();
        finishStopped(text);
    }

    private void finishStopped(String text) {
        stopForeground(STOP_FOREGROUND_DETACH);
        Notifier.update(this, Notifier.status(this, false, text));
        stopSelf();
    }

    private void teardown() {
        if (watchdog != null) { watchdog.shutdownNow(); watchdog = null; }
        if (ssdp != null) { ssdp.stop(); ssdp = null; }
        if (http != null) { http.stop(); http = null; }
        releaseLocks();
        st.running = false;
        st.ip = "";
    }

    // ---------------- locks ----------------

    private void acquireLocks() {
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        mlock = wm.createMulticastLock("dlna-multicast");
        mlock.setReferenceCounted(false);
        mlock.acquire();
        wlock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "dlna-wifi");
        wlock.setReferenceCounted(false);
        wlock.acquire();
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "dlna:stream");
        wake.setReferenceCounted(false);
        wake.acquire();
    }

    private void releaseLocks() {
        try { if (mlock != null && mlock.isHeld()) mlock.release(); } catch (Exception ignored) { }
        try { if (wlock != null && wlock.isHeld()) wlock.release(); } catch (Exception ignored) { }
        try { if (wake != null && wake.isHeld()) wake.release(); } catch (Exception ignored) { }
        mlock = null; wlock = null; wake = null;
    }

    // ---------------- watchdog: IP change, Wi-Fi loss, guard ----------------

    private void startWatchdog() {
        watchdog = Executors.newSingleThreadScheduledExecutor();
        watchdog.scheduleWithFixedDelay(new Runnable() {
            @Override public void run() {
                if (!st.running) return;
                NetUtil.Addr now = NetUtil.find(prefs.iface());
                if (now == null) {
                    if (prefs.autoStop()) control.execute(new Runnable() {
                        @Override public void run() { doStop("Stopped: network lost"); }
                    });
                    return;
                }
                if (prefs.guard() && "Wi-Fi".equals(now.label)) {
                    String ssid = NetUtil.currentSsid(DlnaService.this);
                    if (ssid != null && !prefs.trusted().contains(ssid)) {
                        control.execute(new Runnable() {
                            @Override public void run() { doStop("Stopped: untrusted Wi-Fi"); }
                        });
                        return;
                    }
                }
                if (!now.ip.equals(st.ip)) {
                    control.execute(new Runnable() {
                        @Override public void run() {
                            teardown();
                            doStart();
                        }
                    });
                }
            }
        }, 15, 15, TimeUnit.SECONDS);
    }

    // ---------------- access alerts ----------------

    @Override
    public void onAccess(DeviceRegistry.Device d, String verdict) {
        if (!prefs.alerts()) return;
        long now = System.currentTimeMillis();
        Long last = lastAlert.get(d.ip);
        if (last != null && now - last < prefs.cooldownSec() * 1000L) return;
        lastAlert.put(d.ip, now);
        Notifier.alert(this, st.registry.displayName(d), d.ip, verdict);
    }

    @Override
    public void onDestroy() {
        teardown();
        control.shutdownNow();
        super.onDestroy();
    }
}
