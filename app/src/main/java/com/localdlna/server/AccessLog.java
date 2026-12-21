package com.localdlna.server;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Small persistent access history (last 300 entries). */
public class AccessLog {
    public static class Entry {
        public long ts;
        public String ip, name, what, status;
    }

    private static final int MAX = 300;
    private final ArrayDeque<Entry> q = new ArrayDeque<>();
    private final Map<String, Long> recent = new HashMap<>();
    private final File file;

    public AccessLog(File dir) {
        file = new File(dir, "access.log");
        load();
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ');
    }

    private void load() {
        if (!file.exists()) return;
        try (BufferedReader r = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split("\t", -1);
                if (p.length < 5) continue;
                Entry e = new Entry();
                e.ts = Long.parseLong(p[0]);
                e.ip = p[1]; e.name = p[2]; e.what = p[3]; e.status = p[4];
                q.addFirst(e);
                while (q.size() > MAX) q.removeLast();
            }
        } catch (Exception ignored) { }
        if (file.length() > 200 * 1024) rewrite();
    }

    private void rewrite() {
        try (FileWriter w = new FileWriter(file, false)) {
            List<Entry> l = new ArrayList<>(q);
            for (int i = l.size() - 1; i >= 0; i--) w.write(line(l.get(i)));
        } catch (Exception ignored) { }
    }

    private static String line(Entry e) {
        return e.ts + "\t" + e.ip + "\t" + e.name + "\t" + e.what + "\t" + e.status + "\n";
    }

    public synchronized void add(String ip, String name, String what, String status) {
        long now = System.currentTimeMillis();
        String key = ip + "|" + what + "|" + status;
        Long last = recent.get(key);
        if (last != null && now - last < 60_000) return; // de-duplicate bursts of range requests
        recent.put(key, now);
        if (recent.size() > 500) {
            Iterator<Map.Entry<String, Long>> it = recent.entrySet().iterator();
            while (it.hasNext()) if (now - it.next().getValue() > 60_000) it.remove();
        }
        Entry e = new Entry();
        e.ts = now; e.ip = clean(ip); e.name = clean(name); e.what = clean(what); e.status = clean(status);
        q.addFirst(e);
        while (q.size() > MAX) q.removeLast();
        try (FileWriter w = new FileWriter(file, true)) {
            w.write(line(e));
        } catch (Exception ignored) { }
    }

    public synchronized List<Entry> snapshot(int max) {
        List<Entry> out = new ArrayList<>();
        for (Entry e : q) {
            out.add(e);
            if (out.size() >= max) break;
        }
        return out;
    }
}
