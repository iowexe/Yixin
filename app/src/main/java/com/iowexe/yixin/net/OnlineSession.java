package com.iowexe.yixin.net;

import java.io.Closeable;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Matchmaking through our server, then the game channel between two players.
 *
 * The server pairs players (by score for ranked games) and creates rooms/{id} with seats p0 and
 * p1. Each shot is sent as a move; when it settles the shooter sends the resulting table and the
 * shot's statistics, which the other phone checks against its own simulation and then adopts.
 * At the end both phones send the result to the server, which only scores it if they agree.
 */
public final class OnlineSession {
    public interface Listener {
        void onStatus(String text);
        /** botLevel is 0 for a real opponent, or the AI level (1-5) of a test bot that this phone plays. */
        void onMatched(int me, long seed, int breaker, String opponentName, String opponentUid, String mode, int oppScore, int botLevel);
        void onMove(int n, Map<String, Object> move);
        void onState(int n, Map<String, Object> state);
        void onAim(double angle, double cx, double cy);
        void onChat(int seat, String text);
        void onOpponentLeft();
        void onResult(Map<String, Object> result);
        void onError(String text);
    }

    private final Account acc;
    private final Backend b;
    private final Listener l;
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Random rnd = new Random();
    private volatile boolean searching, closed;
    private volatile String room, mode = "casual";
    private volatile int me = -1;
    private volatile boolean matched;
    private Closeable stream;
    private final Set<String> seen = Collections.synchronizedSet(new HashSet<>());
    private Thread heart;

    public OnlineSession(Account account, Listener listener) {
        this.acc = account;
        this.b = account.backend();
        this.l = listener;
    }

    public String room() { return room; }
    public String mode() { return mode; }

    // ------------------------------------------------------------------ matchmaking

    public void search(String mode) {
        this.mode = mode;
        searching = true;
        net.execute(() -> {
            try {
                l.onStatus("正在连接服务器…");
                acc.ensureSignedIn();
                if (acc.me == null) acc.loadMe();
                long start = System.currentTimeMillis();
                while (searching && !closed) {
                    Map<String, Object> r = acc.call("/queue", Json.map("mode", mode, "bots", true));
                    if ("matched".equals(Json.str(r.get("status")))) {
                        startRoom(Json.str(r.get("room")));
                        return;
                    }
                    long s = (System.currentTimeMillis() - start) / 1000;
                    l.onStatus("正在寻找对手… " + s + " 秒");
                    for (int i = 0; i < 8 && searching && !closed; i++) Thread.sleep(250);
                }
                if (!matched) acc.call("/cancel", Json.map("mode", mode));
            } catch (Exception e) {
                if (!closed) l.onError("连接失败：" + e.getMessage());
            }
        });
    }

    public void cancelSearch() {
        searching = false;
    }

    // ------------------------------------------------------------------ room

    private void startRoom(String id) throws Exception {
        Map<String, Object> r = Json.obj(b.get("rooms/" + id));
        if (r == null) throw new Exception("房间不存在");
        Map<String, Object> p0 = Json.obj(r.get("p0")), p1 = Json.obj(r.get("p1"));
        int seat = p0 != null && b.uid().equals(Json.str(p0.get("uid"))) ? 0 : 1;
        Map<String, Object> opp = seat == 0 ? p1 : p0;
        searching = false;
        room = id;
        me = seat;
        matched = true;
        String oppName = opp != null && Json.str(opp.get("name")) != null ? Json.str(opp.get("name")) : "对手";
        String oppUid = opp != null ? Json.str(opp.get("uid")) : null;
        int oppScore = opp != null ? (int) Json.num(opp.get("r"), 0) : 0;
        Map<String, Object> bot = Json.obj(r.get("bot"));
        int botLevel = bot != null && (int) Json.num(bot.get("seat"), -1) != seat ? (int) Json.num(bot.get("level"), 3) : 0;
        l.onMatched(seat, (long) Json.num(r.get("seed"), 1), (int) Json.num(r.get("breaker"), 0), oppName, oppUid,
                Json.str(r.get("mode")) != null ? Json.str(r.get("mode")) : mode, oppScore, botLevel);
        stream = b.listen("rooms/" + id, new Backend.Listener() {
            @Override public void onEvent(String path, Object data) { dispatch(path, data); }
            @Override public void onError(Exception e) { /* reconnects by itself */ }
        });
        heart = new Thread(() -> {
            while (!closed) {
                touch();
                try { Thread.sleep(15_000); } catch (InterruptedException e) { return; }
            }
        }, "room-heartbeat");
        heart.setDaemon(true);
        heart.start();
    }

    /** Tells the server we are still here. */
    private void touch() {
        final String id = room;
        if (id == null || closed) return;
        try { b.put("rooms/" + id + "/last/p" + me, Backend.SERVER_TIME); } catch (Exception ignored) { }
    }

    private synchronized void dispatch(String path, Object data) {
        if (path == null) return;
        String[] parts = path.equals("/") ? new String[0] : path.substring(1).split("/");
        if (parts.length == 0) {
            Map<String, Object> all = Json.obj(data);
            if (all == null) return;
            for (Map.Entry<String, Object> e : all.entrySet()) dispatch("/" + e.getKey(), e.getValue());
            return;
        }
        String top = parts[0];
        if (parts.length == 1 && (top.equals("moves") || top.equals("states") || top.equals("left") || top.equals("chat"))) {
            Map<String, Object> m = Json.obj(data);
            if (m == null) return;
            for (Map.Entry<String, Object> e : m.entrySet()) dispatch("/" + top + "/" + e.getKey(), e.getValue());
            return;
        }
        switch (top) {
            case "moves": {
                Map<String, Object> m = Json.obj(data);
                if (m == null || (int) Json.num(m.get("by"), -1) == me || !seen.add(parts[1])) return;
                l.onMove(Integer.parseInt(parts[1].substring(1)), m);
                break;
            }
            case "states": {
                Map<String, Object> m = Json.obj(data);
                if (m == null || (int) Json.num(m.get("by"), -1) == me || !seen.add(parts[1])) return;
                l.onState(Integer.parseInt(parts[1].substring(1)), m);
                break;
            }
            case "aim": {
                Map<String, Object> m = Json.obj(data);
                if (m == null || (int) Json.num(m.get("by"), -1) == me) return;
                l.onAim(Json.num(m.get("a"), 0), Json.num(m.get("x"), -1), Json.num(m.get("y"), -1));
                break;
            }
            case "chat": {
                Map<String, Object> m = Json.obj(data);
                if (m == null || parts.length < 2 || !seen.add("c" + parts[1])) return;
                String text = Json.str(m.get("text"));
                if (text != null) l.onChat((int) Json.num(m.get("by"), 0), text);
                break;
            }
            case "left": {
                if (parts.length > 1 && !parts[1].equals(b.uid()) && Json.bool(data) && seen.add("left")) l.onOpponentLeft();
                break;
            }
            default:
                break;
        }
    }

    public int me() { return me; }

    public boolean matched() { return matched; }

    public void sendMove(int n, Map<String, Object> move) {
        if (closed) return;
        move.put("by", (double) me);
        final String id = room;
        seen.add("m" + n);
        net.execute(() -> { retry(() -> b.put("rooms/" + id + "/moves/m" + n, move)); touch(); });
    }

    /** The table before the first shot, for replays. Written once. */
    public void sendInit(Map<String, Object> state) {
        if (closed) return;
        final String id = room;
        net.execute(() -> { try { b.put("rooms/" + id + "/init", state); } catch (Exception ignored) { } });
    }

    public void sendState(int n, Map<String, Object> state) {
        if (closed) return;
        state.put("by", (double) me);
        final String id = room;
        seen.add("s" + n);
        net.execute(() -> { retry(() -> b.put("rooms/" + id + "/states/s" + n, state)); touch(); });
    }

    public void sendChat(String text) {
        if (closed || room == null) return;
        final String id = room;
        String key = "c" + System.currentTimeMillis() + rnd.nextInt(1000);
        seen.add("c" + key);
        net.execute(() -> {
            try {
                b.put("rooms/" + id + "/chat/" + key, Json.map("by", (double) me, "text", text, "t", Backend.SERVER_TIME));
            } catch (FirebaseBackend.HttpError e) {
                l.onError(e.code == 401 ? "你目前被禁言，无法发送聊天" : "聊天发送失败");
            } catch (Exception e) {
                l.onError("聊天发送失败");
            }
        });
    }

    private volatile long lastAim;
    private volatile Map<String, Object> pendingAim;

    /** Live aim for the opponent to watch, at most a few times a second. */
    public void sendAim(double angle, double cx, double cy) {
        if (room == null || closed) return;
        pendingAim = Json.map("by", (double) me, "a", angle, "x", cx, "y", cy);
        long now = System.currentTimeMillis();
        if (now - lastAim < 180) return;
        lastAim = now;
        final String id = room;
        net.execute(() -> {
            Map<String, Object> a = pendingAim;
            if (a == null) return;
            try { b.put("rooms/" + id + "/aim", a); } catch (Exception ignored) { }
        });
    }

    /** Sends our account of the result; the server scores it once both sides agree. */
    public void reportResult(Map<String, Object> report) {
        final String id = room;
        if (id == null) return;
        net.execute(() -> {
            for (int i = 0; i < 12; i++) {
                try {
                    Map<String, Object> r = acc.call("/result", Json.map("room", id, "report", report));
                    String st = Json.str(r.get("status"));
                    if ("done".equals(st) || "void".equals(st)) {
                        l.onResult(r);
                        return;
                    }
                } catch (Exception ignored) { }
                try { Thread.sleep(4000); } catch (InterruptedException e) { return; }
            }
        });
    }

    /** Leaves the room (a forfeit if the game is still on). Queued work such as the result report still runs. */
    public void close(boolean forfeit) {
        closed = true;
        searching = false;
        final String id = room;
        if (stream != null) {
            try { stream.close(); } catch (Exception ignored) { }
        }
        if (heart != null) heart.interrupt();
        if (id != null && forfeit) {
            net.execute(() -> {
                try { b.put("rooms/" + id + "/left/" + b.uid(), true); } catch (Exception ignored) { }
            });
        }
        net.shutdown();
    }

    private interface IoTask { void run() throws Exception; }

    private void retry(IoTask t) {
        for (int i = 0; i < 5; i++) {
            try {
                t.run();
                return;
            } catch (Exception e) {
                try { Thread.sleep(500L << i); } catch (InterruptedException ignored) { return; }
            }
        }
        l.onError("网络不稳定，同步失败");
    }
}
