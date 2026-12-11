package com.iowexe.yixin.net;

/** Firebase project settings. Not secrets: access is controlled by the database rules. */
public final class NetConfig {
    private NetConfig() {}

    public static final String API_KEY = "";
    public static final String DATABASE_URL = "";

    public static boolean configured() {
        return !API_KEY.isEmpty() && !DATABASE_URL.isEmpty();
    }
}
