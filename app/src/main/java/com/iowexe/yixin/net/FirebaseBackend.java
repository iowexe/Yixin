package com.iowexe.yixin.net;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Firebase Realtime Database over its REST API, signed in anonymously. No SDK needed:
 * plain HTTPS requests, and server-sent events for live updates.
 */
public final class FirebaseBackend implements Backend {
    /** Where the sign-in is remembered so the same anonymous player comes back. */
    public interface Store {
        String load();
        void save(String refreshToken);
    }

    private final String apiKey, db;
    private final Store store;
    private volatile String idToken, uid, refreshToken;
    private volatile long expiresAt;
    private volatile long clockOffset;
    /** This app's version code, sent to our server so outdated versions can be refused. */
    public volatile int appVersion;

    public FirebaseBackend(String apiKey, String databaseUrl, Store store) {
        this.apiKey = apiKey;
        this.db = databaseUrl.endsWith("/") ? databaseUrl.substring(0, databaseUrl.length() - 1) : databaseUrl;
        this.store = store;
    }

    @Override
    public synchronized void signIn() throws IOException {
        String saved = store.load();
        boolean ok = false;
        if (saved != null && !saved.isEmpty()) {
            refreshToken = saved;
            try {
                refresh();
                ok = true;
            } catch (IOException ignored) {
                // fall through to a new anonymous account
            }
        }
        if (!ok) {
            String body = request("POST", "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key=" + apiKey,
                    "{\"returnSecureToken\":true}", "application/json", null, null);
            Map<String, Object> r = Json.obj(Json.parse(body));
            if (r == null || r.get("idToken") == null) throw new IOException("sign-in failed");
            idToken = Json.str(r.get("idToken"));
            refreshToken = Json.str(r.get("refreshToken"));
            uid = Json.str(r.get("localId"));
            expiresAt = System.currentTimeMillis() + (long) (Double.parseDouble(String.valueOf(r.get("expiresIn"))) * 1000);
            store.save(refreshToken);
        }
        syncClock();
    }

    private void refresh() throws IOException {
        String form = "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(refreshToken, "UTF-8");
        String body = request("POST", "https://securetoken.googleapis.com/v1/token?key=" + apiKey,
                form, "application/x-www-form-urlencoded", null, null);
        Map<String, Object> r = Json.obj(Json.parse(body));
        if (r == null || r.get("id_token") == null) throw new IOException("refresh failed");
        idToken = Json.str(r.get("id_token"));
        refreshToken = Json.str(r.get("refresh_token"));
        uid = Json.str(r.get("user_id"));
        expiresAt = System.currentTimeMillis() + (long) (Double.parseDouble(String.valueOf(r.get("expires_in"))) * 1000);
        store.save(refreshToken);
    }

    private synchronized String token() throws IOException {
        if (idToken == null) signIn();
        if (System.currentTimeMillis() > expiresAt - 120_000) refresh();
        return idToken;
    }

    private void syncClock() throws IOException {
        long t0 = System.currentTimeMillis();
        put("clock/" + uid, SERVER_TIME);
        Object v = get("clock/" + uid);
        long t1 = System.currentTimeMillis();
        if (v instanceof Number) clockOffset = ((Number) v).longValue() - (t0 + t1) / 2;
    }

    @Override public String uid() { return uid; }

    @Override public long serverNow() { return System.currentTimeMillis() + clockOffset; }

    private String url(String path) throws IOException {
        return db + "/" + path + ".json?auth=" + URLEncoder.encode(token(), "UTF-8");
    }

    @Override
    public Object get(String path) throws IOException {
        return Json.parse(request("GET", url(path), null, null, null, null));
    }

    @Override
    public Object query(String path, String params) throws IOException {
        return Json.parse(request("GET", url(path) + "&" + params, null, null, null, null));
    }

    @Override
    public String idToken() throws IOException {
        return token();
    }

    /** POST JSON to any HTTPS endpoint with our ID token; returns the parsed reply. */
    public Object postJson(String endpoint, Object body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(endpoint).openConnection();
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(10_000);
            c.setReadTimeout(20_000);
            c.setRequestProperty("Authorization", "Bearer " + token());
            c.setRequestProperty("X-App-Version", String.valueOf(appVersion));
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            byte[] b = Json.stringify(body).getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(b.length);
            try (OutputStream os = c.getOutputStream()) { os.write(b); }
            int code = c.getResponseCode();
            InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
            String text = in == null ? "" : readAll(in);
            Object v = Json.parse(text);
            if (code >= 400) {
                Map<String, Object> m = Json.obj(v);
                throw new HttpError(code, m != null && m.get("error") != null ? Json.str(m.get("error")) : text);
            }
            return v;
        } finally {
            c.disconnect();
        }
    }

    @Override
    public Tagged getTagged(String path) throws IOException {
        String[] etag = new String[1];
        String body = request("GET", url(path), null, null, null, etag);
        Tagged t = new Tagged();
        t.value = Json.parse(body);
        t.etag = etag[0];
        return t;
    }

    @Override
    public boolean putIf(String path, Object value, String etag) throws IOException {
        try {
            request("PUT", url(path), Json.stringify(value), "application/json", etag, null);
            return true;
        } catch (HttpError e) {
            if (e.code == 412) return false;
            throw e;
        }
    }

    @Override
    public void put(String path, Object value) throws IOException {
        request("PUT", url(path), Json.stringify(value), "application/json", null, null);
    }

    @Override
    public void delete(String path) throws IOException {
        request("DELETE", url(path), null, null, null, null);
    }

    public static final class HttpError extends IOException {
        public final int code;
        HttpError(int code, String msg) { super("HTTP " + code + ": " + msg); this.code = code; }
    }

    /** One HTTPS request. ifMatch adds a conditional header; etagOut receives the ETag. */
    private static String request(String method, String url, String body, String type, String ifMatch,
                                  String[] etagOut) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        try {
            c.setRequestMethod(method);
            c.setConnectTimeout(10_000);
            c.setReadTimeout(15_000);
            if (etagOut != null) c.setRequestProperty("X-Firebase-ETag", "true");
            if (ifMatch != null) c.setRequestProperty("if-match", ifMatch);
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", type);
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                c.setFixedLengthStreamingMode(b.length);
                try (OutputStream os = c.getOutputStream()) { os.write(b); }
            }
            int code = c.getResponseCode();
            if (etagOut != null) etagOut[0] = c.getHeaderField("ETag");
            InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
            String text = in == null ? "" : readAll(in);
            if (code >= 400) throw new HttpError(code, text);
            return text;
        } finally {
            c.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), StandardCharsets.UTF_8);
    }

    @Override
    public Closeable listen(String path, Listener l) {
        final boolean[] closed = {false};
        final HttpURLConnection[] live = new HttpURLConnection[1];
        Thread t = new Thread(() -> {
            int backoff = 500;
            while (!closed[0]) {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(url(path)).openConnection();
                    live[0] = c;
                    c.setRequestProperty("Accept", "text/event-stream");
                    c.setConnectTimeout(10_000);
                    c.setReadTimeout(90_000);
                    c.setInstanceFollowRedirects(true);
                    if (c.getResponseCode() >= 400) throw new HttpError(c.getResponseCode(), "listen");
                    BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8));
                    String event = null, line;
                    backoff = 500;
                    while (!closed[0] && (line = r.readLine()) != null) {
                        if (line.startsWith("event:")) {
                            event = line.substring(6).trim();
                        } else if (line.startsWith("data:")) {
                            String data = line.substring(5).trim();
                            if ("put".equals(event) || "patch".equals(event)) {
                                Map<String, Object> m = Json.obj(Json.parse(data));
                                if (m == null) continue;
                                String p = Json.str(m.get("path"));
                                Object d = m.get("data");
                                if ("patch".equals(event) && d instanceof Map) {
                                    for (Map.Entry<String, Object> e : Json.obj(d).entrySet()) {
                                        l.onEvent(join(p, e.getKey()), e.getValue());
                                    }
                                } else {
                                    l.onEvent(p, d);
                                }
                            } else if ("cancel".equals(event) || "auth_revoked".equals(event)) {
                                break;
                            }
                        }
                    }
                    c.disconnect();
                } catch (Exception e) {
                    if (closed[0]) break;
                    l.onError(e);
                    try { Thread.sleep(backoff); } catch (InterruptedException ignored) { }
                    backoff = Math.min(8000, backoff * 2);
                }
            }
        }, "firebase-listen");
        t.setDaemon(true);
        t.start();
        return () -> {
            closed[0] = true;
            HttpURLConnection c = live[0];
            if (c != null) c.disconnect();
            t.interrupt();
        };
    }

    static String join(String base, String key) {
        if (base == null || base.equals("/")) return "/" + key;
        return base + "/" + key;
    }
}
