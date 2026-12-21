package com.localdlna.server;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.MediaStore;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Builds a folder tree that mirrors the phone's storage (Movies/, DCIM/Camera/, ...), plus folders added through SAF.
 * Optionally (Settings) the tree is split into Videos / Music / Photos. Nothing is shared until the user switches a folder on.
 */
public class MediaIndexer {
    public static final int T_CONTAINER = 0, T_VIDEO = 1, T_AUDIO = 2, T_IMAGE = 3;

    public static class Node {
        public final String id;
        public final int type;
        public String title;
        public Node parent;
        public List<Node> children;
        public Uri uri, subUri;
        public String mime = "", ext = "", artist = "", album = "", treeKey = "";
        public String shareKey = "";          // set on folders that can be switched on/off
        public long size, durationMs;

        Node(String id, int type, String title) {
            this.id = id;
            this.type = type;
            this.title = title;
            if (type == T_CONTAINER) children = new ArrayList<>();
        }

        public boolean isContainer() { return type == T_CONTAINER; }
    }

    private static final ExecutorService EX = Executors.newSingleThreadExecutor();
    private static final Comparator<Node> CMP = new Comparator<Node>() {
        @Override public int compare(Node a, Node b) {
            if (a.isContainer() != b.isContainer()) return a.isContainer() ? -1 : 1;
            return a.title.compareToIgnoreCase(b.title);
        }
    };

    private volatile Map<String, Node> index = new HashMap<>();
    private final Map<String, Boolean> memo = new ConcurrentHashMap<>();
    private volatile int memoVersion = -1;
    private volatile int updateId = 1;
    public volatile boolean scanning;
    public volatile long lastScan;

    public Node get(String id) { return index.get(id); }
    public int updateId() { return updateId; }
    public boolean hasScanned() { return lastScan > 0; }

    public void scanAsync(final Context c, final Runnable done) {
        final Context app = c.getApplicationContext();
        scanning = true;
        EX.execute(new Runnable() {
            @Override public void run() {
                scan(app);
                if (done != null) new Handler(Looper.getMainLooper()).post(done);
            }
        });
    }

    static String hid(String prefix, String key) {
        long h = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        return prefix + Long.toHexString(h);
    }

    private static void add(Node p, Node c) {
        c.parent = p;
        p.children.add(c);
    }

    public synchronized void scan(Context ctx) {
        scanning = true;
        try {
            Prefs prefs = Prefs.get(ctx);
            ContentResolver cr = ctx.getContentResolver();
            Node root = new Node("0", T_CONTAINER, "Root");
            Map<String, Node> dirs = new HashMap<>();
            Map<String, Uri> subs = findStoreSubtitles(cr);

            if (prefs.groupByType()) {
                Node v = new Node("v", T_CONTAINER, "Videos");
                Node a = new Node("a", T_CONTAINER, "Music");
                Node p = new Node("p", T_CONTAINER, "Photos");
                add(root, v); add(root, a); add(root, p);
                queryStore(cr, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, T_VIDEO, v, "v|", dirs, subs);
                queryStore(cr, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, T_AUDIO, a, "a|", dirs, null);
                queryStore(cr, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, T_IMAGE, p, "p|", dirs, null);
            } else {
                queryStore(cr, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, T_VIDEO, root, "", dirs, subs);
                queryStore(cr, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, T_AUDIO, root, "", dirs, null);
                queryStore(cr, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, T_IMAGE, root, "", dirs, null);
            }

            if (!prefs.safTrees().isEmpty()) {
                Node f = new Node("f", T_CONTAINER, "Added folders");
                add(root, f);
                for (String t : prefs.safTrees()) {
                    try { scanTree(cr, Uri.parse(t), f); } catch (Exception ignored) { }
                }
            }

            Map<String, Node> map = new HashMap<>();
            finish(root, map);
            index = map;
            memo.clear();
            updateId++;
            lastScan = System.currentTimeMillis();
        } finally {
            scanning = false;
        }
    }

    private void finish(Node n, Map<String, Node> map) {
        map.put(n.id, n);
        if (n.children == null) return;
        Iterator<Node> it = n.children.iterator();
        while (it.hasNext()) {
            Node c = it.next();
            if (c.isContainer()) {
                finish(c, map);
                if (c.children.isEmpty() && c.treeKey.isEmpty()) {
                    it.remove();
                    map.remove(c.id);
                }
            } else {
                map.put(c.id, c);
            }
        }
        Collections.sort(n.children, CMP);
    }

    // ---------- MediaStore ----------

    private Map<String, Uri> findStoreSubtitles(ContentResolver cr) {
        Map<String, Uri> m = new HashMap<>();
        try (Cursor c = cr.query(MediaStore.Files.getContentUri("external"),
                new String[]{MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME,
                        MediaStore.MediaColumns.RELATIVE_PATH},
                "lower(" + MediaStore.MediaColumns.DISPLAY_NAME + ") LIKE ?", new String[]{"%.srt"}, null)) {
            if (c == null) return m;
            while (c.moveToNext()) {
                String name = c.getString(1);
                String rel = c.getString(2);
                if (name == null) continue;
                Uri u = ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), c.getLong(0));
                m.put(((rel == null ? "" : rel) + name).toLowerCase(Locale.ROOT), u);
            }
        } catch (Exception ignored) { }
        return m;
    }

    /** Creates the folder chain for a relative path like "Movies/Action/" under top and returns the last folder. */
    private Node dir(Node top, String prefix, String rel, Map<String, Node> dirs) {
        if (rel == null || rel.trim().isEmpty()) rel = "Other/";
        Node cur = top;
        String acc = "";
        for (String seg : rel.split("/")) {
            if (seg.isEmpty()) continue;
            acc += seg + "/";
            String key = prefix + acc;
            Node n = dirs.get(key);
            if (n == null) {
                n = new Node(hid("c", key), T_CONTAINER, seg);
                n.shareKey = hid("s", acc);          // same key in every view, so a switch means the same folder everywhere
                dirs.put(key, n);
                add(cur, n);
            }
            cur = n;
        }
        if (cur == top) return dir(top, prefix, "Other/", dirs);
        return cur;
    }

    private void queryStore(ContentResolver cr, Uri base, int type, Node top, String prefix,
                            Map<String, Node> dirs, Map<String, Uri> subs) {
        List<String> cols = new ArrayList<>();
        cols.add(MediaStore.MediaColumns._ID);
        cols.add(MediaStore.MediaColumns.DISPLAY_NAME);
        cols.add(MediaStore.MediaColumns.SIZE);
        cols.add(MediaStore.MediaColumns.MIME_TYPE);
        cols.add(MediaStore.MediaColumns.RELATIVE_PATH);
        if (type != T_IMAGE) cols.add(MediaStore.MediaColumns.DURATION);
        if (type == T_AUDIO) {
            cols.add(MediaStore.Audio.AudioColumns.ARTIST);
            cols.add(MediaStore.Audio.AudioColumns.ALBUM);
        }
        String sel = type == T_AUDIO ? MediaStore.Audio.AudioColumns.IS_MUSIC + "!=0" : null;
        try (Cursor c = cr.query(base, cols.toArray(new String[0]), sel, null, null)) {
            if (c == null) return;
            int iId = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID);
            int iName = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME);
            int iSize = c.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE);
            int iMime = c.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE);
            int iRel = c.getColumnIndexOrThrow(MediaStore.MediaColumns.RELATIVE_PATH);
            int iDur = type != T_IMAGE ? c.getColumnIndexOrThrow(MediaStore.MediaColumns.DURATION) : -1;
            int iArt = type == T_AUDIO ? c.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.ARTIST) : -1;
            int iAlb = type == T_AUDIO ? c.getColumnIndexOrThrow(MediaStore.Audio.AudioColumns.ALBUM) : -1;
            while (c.moveToNext()) {
                String name = c.getString(iName);
                if (name == null) continue;
                String rel = c.getString(iRel);
                Node folder = dir(top, prefix, rel, dirs);
                Uri u = ContentUris.withAppendedId(base, c.getLong(iId));
                Node n = new Node(hid("i", u.toString()), type, Util.baseOf(name));
                n.uri = u;
                n.ext = Util.extOf(name);
                n.mime = Util.mimeFor(n.ext, c.getString(iMime));
                n.size = c.getLong(iSize);
                if (iDur >= 0) n.durationMs = c.getLong(iDur);
                if (iArt >= 0) {
                    String ar = c.getString(iArt);
                    n.artist = ar == null || ar.equals("<unknown>") ? "" : ar;
                    String al = c.getString(iAlb);
                    n.album = al == null ? "" : al;
                }
                if (subs != null && !subs.isEmpty()) {
                    n.subUri = subs.get(((rel == null ? "" : rel) + Util.baseOf(name) + ".srt").toLowerCase(Locale.ROOT));
                }
                add(folder, n);
            }
        } catch (SecurityException e) {
            // permission not granted: leave empty
        } catch (Exception ignored) { }
    }

    // ---------- Storage Access Framework ----------

    private void scanTree(ContentResolver cr, Uri tree, Node parent) {
        String rootDoc = DocumentsContract.getTreeDocumentId(tree);
        Uri rootUri = DocumentsContract.buildDocumentUriUsingTree(tree, rootDoc);
        String name = "Shared folder";
        try (Cursor c = cr.query(rootUri, new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
        } catch (Exception ignored) { }
        Node n = new Node(hid("c", "saf|" + tree), T_CONTAINER, name);
        n.treeKey = tree.toString();
        n.shareKey = hid("s", "saf|" + tree + "|" + rootDoc);
        add(parent, n);
        walk(cr, tree, rootDoc, n, 0);
    }

    private void walk(ContentResolver cr, Uri tree, String docId, Node parent, int depth) {
        if (depth > 12) return;
        Uri kids = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        List<String[]> entries = new ArrayList<>();
        try (Cursor c = cr.query(kids, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_SIZE}, null, null, null)) {
            if (c == null) return;
            while (c.moveToNext()) {
                entries.add(new String[]{c.getString(0), c.getString(1), c.getString(2), String.valueOf(c.getLong(3))});
            }
        } catch (Exception e) {
            return;
        }
        Map<String, Uri> subs = new HashMap<>();
        for (String[] e : entries) {
            if (e[1] != null && e[1].toLowerCase(Locale.ROOT).endsWith(".srt")) {
                subs.put(Util.baseOf(e[1]).toLowerCase(Locale.ROOT), DocumentsContract.buildDocumentUriUsingTree(tree, e[0]));
            }
        }
        for (String[] e : entries) {
            String name = e[1];
            if (name == null) continue;
            if (DocumentsContract.Document.MIME_TYPE_DIR.equals(e[2])) {
                Node d = new Node(hid("c", "saf|" + tree + "|" + e[0]), T_CONTAINER, name);
                d.shareKey = hid("s", "saf|" + tree + "|" + e[0]);
                add(parent, d);
                walk(cr, tree, e[0], d, depth + 1);
                continue;
            }
            String ext = Util.extOf(name);
            int type = classify(e[2], ext);
            if (type == 0) continue;
            Uri u = DocumentsContract.buildDocumentUriUsingTree(tree, e[0]);
            Node n = new Node(hid("i", u.toString()), type, Util.baseOf(name));
            n.uri = u;
            n.ext = ext;
            n.mime = Util.mimeFor(ext, e[2]);
            try { n.size = Long.parseLong(e[3]); } catch (Exception ignored) { }
            if (type == T_VIDEO) n.subUri = subs.get(Util.baseOf(name).toLowerCase(Locale.ROOT));
            add(parent, n);
        }
    }

    private static int classify(String mime, String ext) {
        if (mime != null) {
            if (mime.startsWith("video/")) return T_VIDEO;
            if (mime.startsWith("audio/")) return T_AUDIO;
            if (mime.startsWith("image/")) return T_IMAGE;
        }
        switch (ext) {
            case "mkv": case "mp4": case "m4v": case "avi": case "mov": case "ts": case "m2ts":
            case "webm": case "wmv": case "flv": case "3gp": case "mpg": case "mpeg":
                return T_VIDEO;
            case "mp3": case "flac": case "m4a": case "aac": case "ogg": case "oga": case "opus": case "wav": case "wma":
                return T_AUDIO;
            case "jpg": case "jpeg": case "png": case "gif": case "webp": case "bmp":
                return T_IMAGE;
            default:
                return 0;
        }
    }

    // ---------- sharing rules ----------
    // A folder is shared when its switch is on. A file is shared when its folder is on and the file is not switched off.
    // A folder with no shared content of its own still shows up for players when something below it is shared (so they can browse down to it).

    private boolean hasShared(Node n, Prefs p) {
        int v = p.version();
        if (v != memoVersion) {
            memo.clear();
            memoVersion = v;
        }
        Boolean b = memo.get(n.id);
        if (b != null) return b;
        boolean r = p.isFolderShared(n.shareKey);
        if (!r && n.children != null) {
            for (Node c : n.children) {
                if (c.isContainer() && hasShared(c, p)) { r = true; break; }
            }
        }
        memo.put(n.id, r);
        return r;
    }

    /** True when a DLNA player must NOT see or fetch this node. */
    public boolean isHidden(Node n, Prefs p) {
        if (n.parent == null) return false;
        if (n.isContainer()) return !hasShared(n, p);
        return p.isHidden(n.id) || !p.isFolderShared(n.parent.shareKey);
    }

    public List<Node> visibleChildren(Node n, Prefs p) {
        List<Node> out = new ArrayList<>();
        if (n.children == null) return out;
        boolean own = p.isFolderShared(n.shareKey);
        for (Node c : n.children) {
            if (c.isContainer()) {
                if (hasShared(c, p)) out.add(c);
            } else if (own && !p.isHidden(c.id)) {
                out.add(c);
            }
        }
        return out;
    }

    /** Keys of this folder and every folder below it. */
    public List<String> keysUnder(Node n) {
        List<String> out = new ArrayList<>();
        collect(n, out);
        return out;
    }

    private void collect(Node n, List<String> out) {
        if (!n.shareKey.isEmpty()) out.add(n.shareKey);
        if (n.children == null) return;
        for (Node c : n.children) if (c.isContainer()) collect(c, out);
    }

    /** {videos, music, photos, folders} currently shared. */
    public int[] counts(Prefs p) {
        int[] r = new int[4];
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Node n : index.values()) {
            if (n.isContainer()) {
                if (!n.shareKey.isEmpty() && p.isFolderShared(n.shareKey) && seen.add(n.shareKey)) r[3]++;
            } else if (n.parent != null && p.isFolderShared(n.parent.shareKey) && !p.isHidden(n.id)) {
                if (n.type == T_VIDEO) r[0]++;
                else if (n.type == T_AUDIO) r[1]++;
                else if (n.type == T_IMAGE) r[2]++;
            }
        }
        return r;
    }
}
