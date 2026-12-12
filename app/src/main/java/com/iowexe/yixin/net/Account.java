package com.iowexe.yixin.net;

import java.io.IOException;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The signed-in player: profile, leaderboard, friends and reports. Everything here blocks, so call
 * it off the UI thread. Scores and stats are only ever written by the server; this class reads them.
 */
public final class Account {
    public static final String[] TIERS = {"铜", "银", "金", "白金", "钻石", "冠军"};

    public static final class Profile {
        public String uid, name = "", code = "";
        public int level = 1, xp, r, games, wins, rg, rw, cg, cw, coins;
        public long lastSeen;
        /** Cues owned through the shop, chests or the admin (level pass cues come from the level). */
        public java.util.Set<String> inv = new java.util.HashSet<>();

        void readWallet(Object o) {
            Map<String, Object> w = Json.obj(o);
            coins = w != null ? (int) Json.num(w.get("coins"), 0) : 0;
            inv = new java.util.HashSet<>();
            Map<String, Object> m = w != null ? Json.obj(w.get("inv")) : null;
            if (m != null) inv.addAll(m.keySet());
        }

        static Profile from(String uid, Object o) {
            Map<String, Object> m = Json.obj(o);
            if (m == null) return null;
            Profile p = new Profile();
            p.uid = uid;
            p.name = Json.str(m.get("name")) != null ? Json.str(m.get("name")) : "玩家";
            p.code = m.get("code") != null ? String.valueOf(m.get("code")) : "";
            p.level = (int) Json.num(m.get("level"), 1);
            p.xp = (int) Json.num(m.get("xp"), 0);
            p.r = (int) Json.num(m.get("r"), 0);
            p.games = (int) Json.num(m.get("games"), 0);
            p.wins = (int) Json.num(m.get("wins"), 0);
            p.rg = (int) Json.num(m.get("rg"), 0);
            p.rw = (int) Json.num(m.get("rw"), 0);
            p.cg = (int) Json.num(m.get("cg"), 0);
            p.cw = (int) Json.num(m.get("cw"), 0);
            return p;
        }

        public String winRate(int w, int g) {
            return g == 0 ? "—" : Math.round(100.0 * w / g) + "%";
        }
    }

    /** Tier name and points; champion only for the world top 100. */
    public static String tierLabel(int r, int worldRank) {
        int t = Math.min(5, r / 100);
        if (t == 5 && (worldRank <= 0 || worldRank > 100)) return "钻石 100 分";
        if (t == 5) return "冠军 " + (r - 500) + " 分";
        return TIERS[t] + " " + (r - t * 100) + " 分";
    }

    public static int tierIndex(int r, int worldRank) {
        int t = Math.min(5, r / 100);
        if (t == 5 && (worldRank <= 0 || worldRank > 100)) return 4;
        return t;
    }

    public static final class Entry {
        public String uid, name;
        public int r, rank;
    }

    private final FirebaseBackend b;
    private volatile String api;
    public volatile Profile me;

    public Account(FirebaseBackend backend) {
        this.b = backend;
    }

    public FirebaseBackend backend() { return b; }

    public synchronized void ensureSignedIn() throws IOException {
        if (b.uid() == null) b.signIn();
    }

    public String uid() { return b.uid(); }

    private String api() throws IOException {
        if (api == null) {
            Object v = b.get("meta/api");
            if (!(v instanceof String) || ((String) v).isEmpty()) throw new IOException("服务器还没部署好");
            api = (String) v;
        }
        return api;
    }

    /** Calls our server. */
    public Map<String, Object> call(String path, Map<String, Object> body) throws IOException {
        ensureSignedIn();
        Map<String, Object> r = Json.obj(b.postJson(api() + path, body));
        return r != null ? r : Json.map();
    }

    public Profile register(String name) throws IOException {
        ensureSignedIn();
        Profile p = Profile.from(b.uid(), call("/register", Json.map("name", name)));
        if (p != null) {
            p.readWallet(b.get("users/" + b.uid() + "/wallet"));
            me = p;
        }
        return p;
    }

    public Profile loadMe() throws IOException {
        ensureSignedIn();
        Profile p = Profile.from(b.uid(), b.get("users/" + b.uid() + "/public"));
        if (p != null) {
            p.readWallet(b.get("users/" + b.uid() + "/wallet"));
            me = p;
        }
        return p;
    }

    /** Buys a shop cue; returns coins left. */
    public int buy(String cueId) throws IOException {
        Map<String, Object> r = call("/buy", Json.map("cue", cueId));
        int coins = (int) Json.num(r.get("coins"), 0);
        if (me != null) { me.coins = coins; me.inv.add(cueId); }
        return coins;
    }

    /** Opens a chest: cue (id), rarity, duplicate, refund, coins. */
    public Map<String, Object> openChest(String chest) throws IOException {
        Map<String, Object> r = call("/chest", Json.map("chest", chest));
        if (me != null) {
            me.coins = (int) Json.num(r.get("coins"), me.coins);
            if (Json.str(r.get("cue")) != null) me.inv.add(Json.str(r.get("cue")));
        }
        return r;
    }

    public Profile load(String uid) throws IOException {
        ensureSignedIn();
        Profile p = Profile.from(uid, b.get("users/" + uid + "/public"));
        if (p != null) {
            p.readWallet(b.get("users/" + uid + "/wallet"));
            Object t = b.get("presence/" + uid);
            if (t instanceof Number) p.lastSeen = ((Number) t).longValue();
        }
        return p;
    }

    public boolean online(Profile p) {
        return p != null && b.serverNow() - p.lastSeen < 120_000;
    }

    public void heartbeat() throws IOException {
        ensureSignedIn();
        b.put("presence/" + b.uid(), Backend.SERVER_TIME);
    }

    // ------------------------------------------------------------------ ranking

    private static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    public List<Entry> leaderboard() throws IOException {
        ensureSignedIn();
        Map<String, Object> m = Json.obj(b.query("ranks", "orderBy=" + enc("\"r\"") + "&limitToLast=100"));
        List<Entry> out = new ArrayList<>();
        if (m == null) return out;
        for (Map.Entry<String, Object> e : m.entrySet()) {
            Map<String, Object> v = Json.obj(e.getValue());
            if (v == null) continue;
            Entry en = new Entry();
            en.uid = e.getKey();
            en.name = Json.str(v.get("n")) != null ? Json.str(v.get("n")) : "玩家";
            en.r = (int) Json.num(v.get("r"), 0);
            out.add(en);
        }
        out.sort((a, c) -> Integer.compare(c.r, a.r));
        for (int i = 0; i < out.size(); i++) out.get(i).rank = i + 1;
        return out;
    }

    /** World position: 1 + number of players with a higher score (capped at 1000). */
    public int worldRank(int r) throws IOException {
        ensureSignedIn();
        Map<String, Object> m = Json.obj(b.query("ranks",
                "orderBy=" + enc("\"r\"") + "&startAt=" + (r + 1) + "&limitToFirst=1000"));
        return 1 + (m == null ? 0 : m.size());
    }

    // ------------------------------------------------------------------ friends

    public List<Profile> friends() throws IOException {
        ensureSignedIn();
        Map<String, Object> m = Json.obj(b.get("friends/" + b.uid()));
        List<Profile> out = new ArrayList<>();
        if (m == null) return out;
        for (String uid : m.keySet()) {
            Profile p = load(uid);
            if (p != null) out.add(p);
        }
        out.sort((a, c) -> Boolean.compare(online(c), online(a)));
        return out;
    }

    public List<Profile> requests() throws IOException {
        ensureSignedIn();
        Map<String, Object> m = Json.obj(b.get("friendReq/" + b.uid()));
        List<Profile> out = new ArrayList<>();
        if (m == null) return out;
        for (String uid : m.keySet()) {
            Profile p = load(uid);
            if (p != null) out.add(p);
        }
        return out;
    }

    public boolean isFriend(String uid) throws IOException {
        ensureSignedIn();
        return b.get("friends/" + b.uid() + "/" + uid) != null;
    }

    /** Sends a friend request to the player with this ID. Returns their name. */
    public String requestByCode(String code) throws IOException {
        ensureSignedIn();
        Object uid = b.get("codes/" + code.trim());
        if (!(uid instanceof String)) throw new IOException("找不到这个 ID");
        return request((String) uid);
    }

    public String request(String uid) throws IOException {
        ensureSignedIn();
        if (uid.equals(b.uid())) throw new IOException("不能加自己为好友");
        Profile p = load(uid);
        if (p == null) throw new IOException("找不到这个玩家");
        // If they already asked us, accept instead.
        if (b.get("friendReq/" + b.uid() + "/" + uid) != null) {
            accept(uid);
            return p.name;
        }
        b.put("friendReq/" + uid + "/" + b.uid(), Json.map("t", Backend.SERVER_TIME));
        return p.name;
    }

    public void accept(String uid) throws IOException {
        ensureSignedIn();
        b.put("friends/" + b.uid() + "/" + uid, true);
        b.put("friends/" + uid + "/" + b.uid(), true);
        b.delete("friendReq/" + b.uid() + "/" + uid);
    }

    public void decline(String uid) throws IOException {
        ensureSignedIn();
        b.delete("friendReq/" + b.uid() + "/" + uid);
    }

    public void unfriend(String uid) throws IOException {
        ensureSignedIn();
        b.delete("friends/" + b.uid() + "/" + uid);
        b.delete("friends/" + uid + "/" + b.uid());
    }

    // ------------------------------------------------------------------ reports

    public static final String[] REPORT_KEYS = {"name", "cheat", "chat"};
    public static final String[] REPORT_LABELS = {"不当名字", "使用第三方程序", "不当聊天内容"};

    /** A message from the game's admin: sent to this player alone, or to everyone (all = true). */
    public static final class Mail {
        public String id, title, body;
        public long t;
        public boolean read, all;
    }

    /** Inbox, newest first. Read and deleted marks live under mailRead/{uid}. */
    public List<Mail> mail() throws IOException {
        ensureSignedIn();
        String me = b.uid();
        Map<String, Object> mine = Json.obj(b.get("mail/" + me));
        Map<String, Object> all = Json.obj(b.get("mailAll"));
        Map<String, Object> marks = Json.obj(b.get("mailRead/" + me));
        List<Mail> out = new ArrayList<>();
        for (int k = 0; k < 2; k++) {
            Map<String, Object> src = k == 0 ? mine : all;
            if (src == null) continue;
            for (Map.Entry<String, Object> e : src.entrySet()) {
                Map<String, Object> m = Json.obj(e.getValue());
                if (m == null) continue;
                Object mark = marks != null ? marks.get(e.getKey()) : null;
                if ("del".equals(mark)) continue;
                Mail x = new Mail();
                x.id = e.getKey();
                x.title = Json.str(m.get("title"));
                x.body = Json.str(m.get("body"));
                x.t = (long) Json.num(m.get("t"), 0);
                x.all = k == 1;
                x.read = mark != null;
                out.add(x);
            }
        }
        java.util.Collections.sort(out, (p, q) -> Long.compare(q.t, p.t));
        return out;
    }

    public int unreadMail() throws IOException {
        int n = 0;
        for (Mail m : mail()) if (!m.read) n++;
        return n;
    }

    public void markRead(Mail m) throws IOException {
        ensureSignedIn();
        b.put("mailRead/" + b.uid() + "/" + m.id, true);
        m.read = true;
    }

    public void deleteMail(Mail m) throws IOException {
        ensureSignedIn();
        if (!m.all) b.delete("mail/" + b.uid() + "/" + m.id);
        b.put("mailRead/" + b.uid() + "/" + m.id, "del");
    }

    public void report(String uid, String reason, String room, String text) throws IOException {
        call("/report", Json.map("target", uid, "reason", reason, "room", room == null ? "" : room,
                "text", text == null ? "" : text));
    }
}
