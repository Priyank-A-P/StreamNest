package com.localdlna.server;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import androidx.core.app.NotificationCompat;

public class Notifier {
    public static final String CH_STATUS = "server_status";
    public static final String CH_ALERT = "device_alerts";
    public static final int ID_STATUS = 1;

    public static void createChannels(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        NotificationChannel s = new NotificationChannel(CH_STATUS, "Server control", NotificationManager.IMPORTANCE_LOW);
        s.setDescription("Persistent server status with Start / Stop / Restart");
        nm.createNotificationChannel(s);
        NotificationChannel a = new NotificationChannel(CH_ALERT, "Device access alerts", NotificationManager.IMPORTANCE_DEFAULT);
        a.setDescription("Shown when a device accesses your server");
        nm.createNotificationChannel(a);
    }

    private static PendingIntent svc(Context c, String action, int req, String ip, boolean foreground) {
        Intent i = new Intent(c, DlnaService.class).setAction(action);
        if (ip != null) i.putExtra(DlnaService.EXTRA_IP, ip);
        int flags = PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT;
        return foreground ? PendingIntent.getForegroundService(c, req, i, flags) : PendingIntent.getService(c, req, i, flags);
    }

    private static PendingIntent open(Context c, boolean serverTab, int req) {
        Intent i = new Intent(c, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (serverTab) i.putExtra("tab", "server");
        return PendingIntent.getActivity(c, req, i, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    public static Notification status(Context c, boolean running, String text) {
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CH_STATUS)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(running ? "StreamNest: Running" : "StreamNest: Stopped")
                .setContentText(text)
                .setContentIntent(open(c, false, 10))
                .setOnlyAlertOnce(true)
                .setOngoing(running)
                .setCategory(NotificationCompat.CATEGORY_SERVICE);
        if (running) {
            b.addAction(0, "Stop", svc(c, DlnaService.ACTION_STOP, 11, null, true));
            b.addAction(0, "Restart", svc(c, DlnaService.ACTION_RESTART, 12, null, true));
        } else {
            b.addAction(0, "Start", svc(c, DlnaService.ACTION_START, 13, null, true));
        }
        return b.build();
    }

    public static void update(Context c, Notification n) {
        ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(ID_STATUS, n);
    }

    @SuppressWarnings("MissingPermission")
    public static void alert(Context c, String name, String ip, String verdict) {
        String what = verdict == null ? "accessed your DLNA server"
                : verdict.equals("PENDING") ? "is waiting for approval"
                : "was denied (" + verdict.toLowerCase() + ")";
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CH_ALERT)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Device access")
                .setContentText(name + " (" + ip + ") " + what)
                .setContentIntent(open(c, true, 20))
                .setAutoCancel(true)
                .addAction(0, "View Devices", open(c, true, 21))
                .addAction(0, "Block IP", svc(c, DlnaService.ACTION_BLOCK, 1000 + Math.abs(ip.hashCode() % 100000), ip, false));
        try {
            ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).notify(alertId(ip), b.build());
        } catch (Exception ignored) { }
    }

    public static int alertId(String ip) { return 100 + Math.abs(ip.hashCode() % 100000); }
}
