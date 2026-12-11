package com.iowexe.yixin.net;

import java.io.Closeable;
import java.io.IOException;

/** The few realtime-database operations online play needs. Paths have no leading slash. */
public interface Backend {
    /** A value written as this is replaced by the server's clock (ms). */
    Object SERVER_TIME = Json.map(".sv", "timestamp");

    final class Tagged {
        public String etag;
        public Object value;
    }

    interface Listener {
        /** path is relative to the listened path, "/" for the whole thing. */
        void onEvent(String path, Object data);
        void onError(Exception e);
    }

    void signIn() throws IOException;
    String uid();
    /** Current server time in ms, estimated from the local clock. */
    long serverNow();

    Object get(String path) throws IOException;
    /** GET with extra query parameters, e.g. orderBy="r"&limitToLast=100 (already URL-encoded). */
    Object query(String path, String params) throws IOException;
    /** A fresh ID token for calling our own server. */
    String idToken() throws IOException;
    Tagged getTagged(String path) throws IOException;
    /** Writes only if the value still has this etag. Returns false if someone changed it first. */
    boolean putIf(String path, Object value, String etag) throws IOException;
    void put(String path, Object value) throws IOException;
    void delete(String path) throws IOException;
    /** Streams changes under path until closed. */
    Closeable listen(String path, Listener l);
}
