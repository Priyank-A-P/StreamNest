package com.localdlna.server;

import android.content.Context;

/** Process-wide shared state read by the UI and written by the service. */
public class ServerState {
    private static ServerState inst;

    public final Prefs prefs;
    public final MediaIndexer indexer = new MediaIndexer();
    public final DeviceRegistry registry;
    public final AccessLog log;

    public volatile boolean running, starting;
    public volatile String ip = "", ifaceLabel = "", ifName = "", error = "", name = "";
    public volatile int port;
    public volatile long startedAt;

    public static synchronized ServerState get(Context c) {
        if (inst == null) inst = new ServerState(c.getApplicationContext());
        return inst;
    }

    private ServerState(Context c) {
        prefs = Prefs.get(c);
        registry = new DeviceRegistry(prefs);
        log = new AccessLog(c.getFilesDir());
    }

    public String url() { return ip.isEmpty() ? "" : "http://" + ip + ":" + port; }
}
