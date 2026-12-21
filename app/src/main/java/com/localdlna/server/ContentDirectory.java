package com.localdlna.server;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** DIDL-Lite generation and Browse handling for the ContentDirectory service. */
public class ContentDirectory {
    public static final String FEATURES = "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000";

    public static class BrowseResult {
        public String didl = "";
        public int returned, total;
        public int fault;         // 0 = ok, otherwise UPnP error code
        public String faultText = "";
    }

    private final ServerState st;
    private final String base;

    public ContentDirectory(ServerState st, String base) {
        this.st = st;
        this.base = base;
    }

    public BrowseResult browse(String objectId, String flag, int start, int count) {
        BrowseResult r = new BrowseResult();
        MediaIndexer.Node n = st.indexer.get(objectId == null || objectId.isEmpty() ? "0" : objectId);
        if (n == null || st.indexer.isHidden(n, st.prefs)) {
            r.fault = 701;
            r.faultText = "No such object";
            return r;
        }
        List<MediaIndexer.Node> list = new ArrayList<>();
        if ("BrowseMetadata".equals(flag)) {
            list.add(n);
            r.total = 1;
        } else {
            if (!n.isContainer()) {
                r.fault = 710;
                r.faultText = "No such container";
                return r;
            }
            List<MediaIndexer.Node> all = st.indexer.visibleChildren(n, st.prefs);
            r.total = all.size();
            int from = Math.max(0, Math.min(start, all.size()));
            int to = count <= 0 ? all.size() : Math.min(all.size(), from + count);
            list.addAll(all.subList(from, to));
        }
        r.returned = list.size();
        r.didl = didl(list);
        return r;
    }

    private String didl(List<MediaIndexer.Node> nodes) {
        StringBuilder b = new StringBuilder(2048);
        b.append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\"")
                .append(" xmlns:dc=\"http://purl.org/dc/elements/1.1/\"")
                .append(" xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\"")
                .append(" xmlns:dlna=\"urn:schemas-dlna-org:metadata-1-0/\"")
                .append(" xmlns:sec=\"http://www.sec.co.kr/\">");
        for (MediaIndexer.Node n : nodes) {
            String parent = n.parent == null ? "-1" : n.parent.id;
            if (n.isContainer()) {
                b.append("<container id=\"").append(Util.xmlEsc(n.id)).append("\" parentID=\"").append(Util.xmlEsc(parent))
                        .append("\" restricted=\"1\" searchable=\"0\" childCount=\"")
                        .append(st.indexer.visibleChildren(n, st.prefs).size()).append("\">")
                        .append("<dc:title>").append(Util.xmlEsc(n.title)).append("</dc:title>")
                        .append("<upnp:class>object.container.storageFolder</upnp:class></container>");
                continue;
            }
            String cls = n.type == MediaIndexer.T_VIDEO ? "object.item.videoItem"
                    : n.type == MediaIndexer.T_AUDIO ? "object.item.audioItem.musicTrack"
                    : "object.item.imageItem.photo";
            String url = base + "/media/" + n.id + "." + (n.ext.isEmpty() ? "bin" : n.ext);
            b.append("<item id=\"").append(Util.xmlEsc(n.id)).append("\" parentID=\"").append(Util.xmlEsc(parent))
                    .append("\" restricted=\"1\"><dc:title>").append(Util.xmlEsc(n.title)).append("</dc:title>")
                    .append("<upnp:class>").append(cls).append("</upnp:class>");
            if (!n.artist.isEmpty()) b.append("<upnp:artist>").append(Util.xmlEsc(n.artist)).append("</upnp:artist>");
            if (!n.album.isEmpty()) b.append("<upnp:album>").append(Util.xmlEsc(n.album)).append("</upnp:album>");
            b.append("<res protocolInfo=\"http-get:*:").append(Util.xmlEsc(n.mime)).append(":").append(FEATURES).append("\"");
            if (n.size > 0) b.append(" size=\"").append(n.size).append("\"");
            if (n.durationMs > 0) b.append(" duration=\"").append(Util.fmtDuration(n.durationMs)).append("\"");
            b.append(">").append(Util.xmlEsc(url)).append("</res>");
            if (n.subUri != null) {
                String sub = base + "/sub/" + n.id + ".srt";
                b.append("<res protocolInfo=\"http-get:*:text/srt:*\">").append(Util.xmlEsc(sub)).append("</res>");
                b.append("<sec:CaptionInfoEx sec:type=\"srt\">").append(Util.xmlEsc(sub)).append("</sec:CaptionInfoEx>");
            }
            b.append("</item>");
        }
        b.append("</DIDL-Lite>");
        return b.toString();
    }

    public static String protocolInfoList() {
        String[] mimes = {"video/mp4", "video/x-matroska", "video/x-msvideo", "video/quicktime", "video/mpeg", "video/webm",
                "video/mp2t", "video/x-ms-wmv", "audio/mpeg", "audio/mp4", "audio/flac", "audio/ogg", "audio/wav",
                "audio/aac", "image/jpeg", "image/png", "image/gif", "image/webp", "image/bmp"};
        StringBuilder b = new StringBuilder();
        for (String m : mimes) {
            if (b.length() > 0) b.append(',');
            b.append("http-get:*:").append(m).append(':').append("*");
        }
        return b.toString().toLowerCase(Locale.ROOT);
    }
}
