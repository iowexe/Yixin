package com.iowexe.yixin.net;

/** Firebase project settings. Not secrets: access is controlled by the database rules. */
public final class NetConfig {
    private NetConfig() {}

    public static final String API_KEY = "AIzaSyDVquAJkNsPF1TrgYMRclXreTkfrSFulUI";
    public static final String DATABASE_URL = "https://ball-91e2a-default-rtdb.asia-southeast1.firebasedatabase.app";

    public static boolean configured() {
        return !API_KEY.isEmpty() && !DATABASE_URL.isEmpty();
    }
}
