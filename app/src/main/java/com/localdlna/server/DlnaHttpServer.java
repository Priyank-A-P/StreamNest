package com.localdlna.server;

import android.content.Context;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import fi.iki.elonen.NanoHTTPD;

/** Read-only HTTP server: UPnP description, SOAP control, and byte-range media streaming (Direct Play). */
public class DlnaHttpServer extends NanoHTTPD {

    public interface Listener {
        void onAccess(DeviceRegistry.Device d, String verdict);
    }

    public static final String SERVER_HEADER = "Android UPnP/1.0 StreamNest/2.0";
    private static final String CDS = "urn:schemas-upnp-org:service:ContentDirectory:1";
    private static final String CMS = "urn:schemas-upnp-org:service:ConnectionManager:1";

    private final Context ctx;
    private final ServerState st;
    private final Prefs prefs;
    private final Listener listener;
    private final String uuid, name, base;
    private final ContentDirectory cds;
    private final Map<String, String> assetCache = new HashMap<>();

    public DlnaHttpServer(Context ctx, ServerState st, String ip, int port, String uuid, String name, Listener l) {
        super(ip, port);
        this.ctx = ctx.getApplicationContext();
        this.st = st;
        this.prefs = st.prefs;
        this.listener = l;
        this.uuid = uuid;
        this.name = name;
        this.base = "http://" + ip + ":" + port;
        this.cds = new ContentDirectory(st, base);
    }

    @Override
    public Response serve(IHTTPSession s) {
        String ip = s.getRemoteIpAddress();
        String uri = s.getUri();
        Map<String, String> h = s.getHeaders();
        DeviceRegistry.Device d = st.registry.touch(ip, h.get("user-agent"));
        String verdict = st.registry.verdict(ip);
        listener.onAccess(d, verdict);
        if (verdict != null) {
            st.log.add(ip, st.registry.displayName(d), uri, verdict);
            return plain(Response.Status.FORBIDDEN, "Forbidden");
        }
        try {
            return route(s, d, uri);
        } catch (Exception e) {
            return plain(Response.Status.INTERNAL_ERROR, "Internal error");
        }
    }

    private Response route(IHTTPSession s, DeviceRegistry.Device d, String uri) throws Exception {
        String method = s.getMethod() == null ? "GET" : s.getMethod().name();
        if (uri.equals("/description.xml")) return xml(descriptionXml());
        if (uri.equals("/cds.xml")) return xml(asset("cds.xml"));
        if (uri.equals("/cms.xml")) return xml(asset("cms.xml"));
        if (uri.equals("/cds/control") && method.equals("POST")) return soap(s, d, true);
        if (uri.equals("/cms/control") && method.equals("POST")) return soap(s, d, false);
        if (uri.endsWith("/event")) {
            Response r = newFixedLengthResponse(Response.Status.OK, "text/plain", "");
            if (method.equals("SUBSCRIBE")) {
                r.addHeader("SID", "uuid:" + UUID.randomUUID());
                r.addHeader("TIMEOUT", "Second-1800");
            }
            r.addHeader("SERVER", SERVER_HEADER);
            return r;
        }
        if (uri.startsWith("/media/")) return media(s, d, false);
        if (uri.startsWith("/sub/")) return media(s, d, true);
        if (uri.equals("/")) return plain(Response.Status.OK, name + " is running (DLNA media server).");
        return plain(Response.Status.NOT_FOUND, "Not found");
    }

    // ---------------- helpers ----------------

    private Response plain(Response.IStatus status, String text) {
        return newFixedLengthResponse(status, "text/plain", text);
    }

    private Response xml(String body) {
        Response r = newFixedLengthResponse(Response.Status.OK, "text/xml; charset=\"utf-8\"", body);
        r.addHeader("SERVER", SERVER_HEADER);
        r.addHeader("EXT", "");
        return r;
    }

    private String asset(String file) throws Exception {
        synchronized (assetCache) {
            String c = assetCache.get(file);
            if (c != null) return c;
            try (InputStream in = ctx.getAssets().open(file)) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[4096];
                int n;
                while ((n = in.read(b)) > 0) o.write(b, 0, n);
                c = o.toString("UTF-8");
            }
            assetCache.put(file, c);
            return c;
        }
    }

    private String descriptionXml() {
        return "<?xml version=\"1.0\"?>\n"
                + "<root xmlns=\"urn:schemas-upnp-org:device-1-0\" xmlns:dlna=\"urn:schemas-dlna-org:device-1-0\">"
                + "<specVersion><major>1</major><minor>0</minor></specVersion>"
                + "<device>"
                + "<deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>"
                + "<friendlyName>" + Util.xmlEsc(name) + "</friendlyName>"
                + "<manufacturer>StreamNest</manufacturer>"
                + "<modelDescription>StreamNest Media Server</modelDescription>"
                + "<modelName>StreamNest</modelName>"
                + "<modelNumber>1.0</modelNumber>"
                + "<UDN>uuid:" + uuid + "</UDN>"
                + "<dlna:X_DLNADOC>DMS-1.50</dlna:X_DLNADOC>"
                + "<serviceList>"
                + "<service><serviceType>" + CDS + "</serviceType><serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId>"
                + "<SCPDURL>/cds.xml</SCPDURL><controlURL>/cds/control</controlURL><eventSubURL>/cds/event</eventSubURL></service>"
                + "<service><serviceType>" + CMS + "</serviceType><serviceId>urn:upnp-org:serviceId:ConnectionManager</serviceId>"
                + "<SCPDURL>/cms.xml</SCPDURL><controlURL>/cms/control</controlURL><eventSubURL>/cms/event</eventSubURL></service>"
                + "</serviceList></device></root>";
    }

    // ---------------- SOAP ----------------

    private static String arg(String body, String tag) {
        Matcher m = Pattern.compile("<(?:\\w+:)?" + tag + "(?:\\s[^>]*)?>([^<]*)</(?:\\w+:)?" + tag + ">").matcher(body);
        return m.find() ? unescape(m.group(1)) : "";
    }

    private static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&");
    }

    private static int toInt(String s, int def) {
        try { return Integer.parseInt(s.trim()); } catch (Exception e) { return def; }
    }

    private Response soap(IHTTPSession s, DeviceRegistry.Device d, boolean isCds) throws Exception {
        Map<String, String> files = new HashMap<>();
        s.parseBody(files);
        String body = files.get("postData");
        if (body == null) body = "";
        String action = s.getHeaders().get("soapaction");
        action = action == null ? "" : action.replace("\"", "").trim();
        int hash = action.indexOf('#');
        if (hash >= 0) action = action.substring(hash + 1);
        String svc = isCds ? CDS : CMS;

        String out;
        if (isCds) {
            switch (action) {
                case "Browse": {
                    String objId = arg(body, "ObjectID");
                    String flag = arg(body, "BrowseFlag");
                    ContentDirectory.BrowseResult r = cds.browse(objId, flag, toInt(arg(body, "StartingIndex"), 0),
                            toInt(arg(body, "RequestedCount"), 0));
                    if (r.fault != 0) return fault(r.fault, r.faultText);
                    MediaIndexer.Node n = st.indexer.get(objId.isEmpty() ? "0" : objId);
                    if (n != null && "BrowseDirectChildren".equals(flag)) {
                        st.log.add(d.ip, st.registry.displayName(d), "Browse: " + n.title, "OK");
                    }
                    out = "<Result>" + Util.xmlEsc(r.didl) + "</Result><NumberReturned>" + r.returned
                            + "</NumberReturned><TotalMatches>" + r.total + "</TotalMatches><UpdateID>"
                            + st.indexer.updateId() + "</UpdateID>";
                    action = "Browse";
                    break;
                }
                case "GetSystemUpdateID":
                    out = "<Id>" + st.indexer.updateId() + "</Id>";
                    break;
                case "GetSearchCapabilities":
                    out = "<SearchCaps></SearchCaps>";
                    break;
                case "GetSortCapabilities":
                    out = "<SortCaps></SortCaps>";
                    break;
                default:
                    return fault(401, "Invalid Action");
            }
        } else {
            switch (action) {
                case "GetProtocolInfo":
                    out = "<Source>" + Util.xmlEsc(ContentDirectory.protocolInfoList()) + "</Source><Sink></Sink>";
                    break;
                case "GetCurrentConnectionIDs":
                    out = "<ConnectionIDs>0</ConnectionIDs>";
                    break;
                case "GetCurrentConnectionInfo":
                    out = "<RcsID>-1</RcsID><AVTransportID>-1</AVTransportID><ProtocolInfo></ProtocolInfo>"
                            + "<PeerConnectionManager></PeerConnectionManager><PeerConnectionID>-1</PeerConnectionID>"
                            + "<Direction>Output</Direction><Status>OK</Status>";
                    break;
                default:
                    return fault(401, "Invalid Action");
            }
        }
        String env = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
                + "<s:Body><u:" + action + "Response xmlns:u=\"" + svc + "\">" + out + "</u:" + action + "Response></s:Body></s:Envelope>";
        return xml(env);
    }

    private Response fault(int code, String text) {
        String env = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">"
                + "<s:Body><s:Fault><faultcode>s:Client</faultcode><faultstring>UPnPError</faultstring><detail>"
                + "<UPnPError xmlns=\"urn:schemas-upnp-org:control-1-0\"><errorCode>" + code + "</errorCode>"
                + "<errorDescription>" + Util.xmlEsc(text) + "</errorDescription></UPnPError></detail></s:Fault></s:Body></s:Envelope>";
        Response r = newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/xml; charset=\"utf-8\"", env);
        r.addHeader("SERVER", SERVER_HEADER);
        r.addHeader("EXT", "");
        return r;
    }

    // ---------------- media (HTTP Range / 206) ----------------

    private Response media(IHTTPSession s, DeviceRegistry.Device d, boolean sub) {
        String uri = s.getUri();
        String file = uri.substring(uri.lastIndexOf('/') + 1);
        int dot = file.indexOf('.');
        String id = dot > 0 ? file.substring(0, dot) : file;
        MediaIndexer.Node n = st.indexer.get(id);
        if (n == null || n.isContainer() || st.indexer.isHidden(n, prefs)) return plain(Response.Status.NOT_FOUND, "Not found");
        android.net.Uri u = sub ? n.subUri : n.uri;
        if (u == null) return plain(Response.Status.NOT_FOUND, "Not found");

        String method = s.getMethod() == null ? "GET" : s.getMethod().name();
        boolean head = method.equals("HEAD");
        Map<String, String> h = s.getHeaders();
        if (!sub) {
            d.currentFile = n.title;
            st.log.add(d.ip, st.registry.displayName(d), "Streaming: " + n.title, "OK");
        }

        ParcelFileDescriptor pfd;
        long size;
        try {
            pfd = ctx.getContentResolver().openFileDescriptor(u, "r");
            if (pfd == null) return plain(Response.Status.NOT_FOUND, "Not found");
            size = pfd.getStatSize();
            if (size <= 0) size = n.size;
        } catch (Exception e) {
            return plain(Response.Status.NOT_FOUND, "Not found");
        }
        String mime = sub ? "application/x-subrip" : n.mime;

        try {
            if (size <= 0) { // unknown length: stream without range support
                Response r = newChunkedResponse(Response.Status.OK, mime, new FileInputStream(pfd.getFileDescriptor()));
                return r;
            }
            long start = 0, end = size - 1;
            boolean partial = false;
            String range = h.get("range");
            if (range != null && range.startsWith("bytes=")) {
                String spec = range.substring(6).split(",")[0].trim();
                int dash = spec.indexOf('-');
                try {
                    String a = spec.substring(0, dash), b = spec.substring(dash + 1);
                    if (a.isEmpty()) {
                        start = Math.max(0, size - Long.parseLong(b));
                    } else {
                        start = Long.parseLong(a);
                        if (!b.isEmpty()) end = Math.min(end, Long.parseLong(b));
                    }
                    partial = true;
                } catch (Exception e) {
                    partial = false;
                    start = 0;
                    end = size - 1;
                }
                if (partial && (start >= size || start > end)) {
                    pfd.close();
                    Response r = newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "");
                    r.addHeader("Content-Range", "bytes */" + size);
                    return r;
                }
            }
            long len = end - start + 1;
            InputStream in;
            if (head) {
                pfd.close();
                in = new ByteArrayInputStream(new byte[0]);
            } else {
                in = new RangeStream(pfd, start, len, st.registry, d);
            }
            Response r = newFixedLengthResponse(partial ? Response.Status.PARTIAL_CONTENT : Response.Status.OK, mime, in, len);
            r.addHeader("Accept-Ranges", "bytes");
            if (partial) r.addHeader("Content-Range", "bytes " + start + "-" + end + "/" + size);
            r.addHeader("transferMode.dlna.org", n.type == MediaIndexer.T_IMAGE ? "Interactive" : "Streaming");
            r.addHeader("contentFeatures.dlna.org", ContentDirectory.FEATURES);
            if (!sub && n.subUri != null && "1".equals(h.get("getcaptioninfo.sec"))) {
                r.addHeader("CaptionInfo.sec", base + "/sub/" + n.id + ".srt");
            }
            return r;
        } catch (Exception e) {
            try { pfd.close(); } catch (Exception ignored) { }
            return plain(Response.Status.INTERNAL_ERROR, "Error");
        }
    }
}
