package com.localdlna.server;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.appcompat.app.AppCompatDelegate;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Single place for all settings. Hot sets (hidden/blocked/allowed) are cached in memory. */
public class Prefs {
    private static Prefs inst;
    private final SharedPreferences sp;
    private volatile Set<String> hidden, blocked, allowed, sharedFolders;
    private volatile int version;

    public static synchronized Prefs get(Context c) {
        if (inst == null) inst = new Prefs(c.getApplicationContext());
        return inst;
    }

    private Prefs(Context c) {
        sp = c.getSharedPreferences(c.getPackageName() + "_preferences", Context.MODE_PRIVATE);
        hidden = load("hidden");
        blocked = load("blocked");
        allowed = load("allowed");
        sharedFolders = load("shared_folders");
    }

    public SharedPreferences raw() { return sp; }

    private Set<String> load(String k) {
        return Collections.unmodifiableSet(new HashSet<>(sp.getStringSet(k, Collections.<String>emptySet())));
    }

    private void save(String k, Set<String> s) {
        sp.edit().putStringSet(k, new HashSet<>(s)).apply();
    }

    public static void applyTheme(String t) {
        int mode = "light".equals(t) ? AppCompatDelegate.MODE_NIGHT_NO
                : "dark".equals(t) ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        AppCompatDelegate.setDefaultNightMode(mode);
    }

    public String theme() { return sp.getString("theme", "system"); }

    public String serverName() {
        String s = sp.getString("server_name", "");
        s = s == null ? "" : s.trim();
        return s.isEmpty() ? "StreamNest - " + Build.MODEL : s;
    }

    public int port() {
        try {
            int p = Integer.parseInt(sp.getString("port", "8200").trim());
            return (p < 1024 || p > 65535) ? 8200 : p;
        } catch (Exception e) {
            return 8200;
        }
    }

    public String iface() { return sp.getString("iface", "auto"); }
    public boolean autoStop() { return sp.getBoolean("auto_stop", true); }
    public boolean alerts() { return sp.getBoolean("alerts", true); }
    public boolean approveNew() { return sp.getBoolean("approve_new", false); }
    public boolean appLock() { return sp.getBoolean("app_lock", false); }
    public boolean guard() { return sp.getBoolean("guard", false); }
    public boolean groupByType() { return sp.getBoolean("group_by_type", false); }

    public int cooldownSec() {
        try { return Integer.parseInt(sp.getString("cooldown", "300")); } catch (Exception e) { return 300; }
    }

    public boolean onboarded() { return sp.getBoolean("onboarded", false); }
    public void setOnboarded(boolean v) { sp.edit().putBoolean("onboarded", v).apply(); }

    public synchronized String uuid() {
        String u = sp.getString("uuid", null);
        if (u == null) {
            u = UUID.randomUUID().toString();
            sp.edit().putString("uuid", u).apply();
        }
        return u;
    }

    // ---- trusted Wi-Fi ----
    public Set<String> trusted() { return new HashSet<>(sp.getStringSet("trusted", Collections.<String>emptySet())); }
    public void setTrusted(Set<String> s) { save("trusted", s); }

    // ---- SAF trees ----
    public Set<String> safTrees() { return new HashSet<>(sp.getStringSet("saf_trees", Collections.<String>emptySet())); }
    public void setSafTrees(Set<String> s) { save("saf_trees", s); }

    // ---- shared folders (nothing is shared until the user switches a folder on) ----
    public int version() { return version; }
    public boolean isFolderShared(String key) { return key != null && !key.isEmpty() && sharedFolders.contains(key); }
    public int sharedFolderCount() { return sharedFolders.size(); }

    public synchronized void setFoldersShared(java.util.Collection<String> keys, boolean on) {
        Set<String> n = new HashSet<>(sharedFolders);
        if (on) n.addAll(keys); else n.removeAll(keys);
        sharedFolders = Collections.unmodifiableSet(n);
        version++;
        save("shared_folders", n);
    }

    // ---- files the user switched off inside a shared folder ----
    public boolean isHidden(String id) { return hidden.contains(id); }
    public synchronized void setHidden(String id, boolean h) {
        Set<String> n = new HashSet<>(hidden);
        if (h) n.add(id); else n.remove(id);
        hidden = Collections.unmodifiableSet(n);
        save("hidden", n);
    }

    // ---- device policy ----
    public boolean isBlocked(String ip) { return blocked.contains(ip); }
    public boolean isAllowed(String ip) { return allowed.contains(ip); }

    public synchronized void block(String ip) {
        Set<String> b = new HashSet<>(blocked); b.add(ip);
        Set<String> a = new HashSet<>(allowed); a.remove(ip);
        blocked = Collections.unmodifiableSet(b);
        allowed = Collections.unmodifiableSet(a);
        save("blocked", b);
        save("allowed", a);
    }

    public synchronized void unblock(String ip) {
        Set<String> b = new HashSet<>(blocked); b.remove(ip);
        blocked = Collections.unmodifiableSet(b);
        save("blocked", b);
        allow(ip);
    }

    public synchronized void allow(String ip) {
        Set<String> a = new HashSet<>(allowed); a.add(ip);
        Set<String> b = new HashSet<>(blocked); b.remove(ip);
        allowed = Collections.unmodifiableSet(a);
        blocked = Collections.unmodifiableSet(b);
        save("allowed", a);
        save("blocked", b);
    }

    // ---- nicknames ----
    public String nickname(String ip) { return sp.getString("nick_" + ip, ""); }
    public void setNickname(String ip, String n) {
        if (n == null || n.trim().isEmpty()) sp.edit().remove("nick_" + ip).apply();
        else sp.edit().putString("nick_" + ip, n.trim()).apply();
    }
}
