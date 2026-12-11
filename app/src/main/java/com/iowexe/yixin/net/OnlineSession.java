package com.iowexe.yixin.net;

import java.io.Closeable;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Random matchmaking and the game channel between two players.
 *
 * Lobby: a single slot, lobby/waiting = {uid, room, t}. A player who finds it empty (or stale)
 * creates a room and takes the slot; the next player clears the slot and joins that room. Both
 * steps are compare-and-set on the slot's ETag, so two players can never grab the same opponent.
 *
 * Room: rooms/{id} = {host, guest, seed, breaker, moves/mN, states/sN, aim, left/{uid}}.
 * Player 0 is the host, 1 the guest. Each shot is sent as a move, and after it settles the shooter
 * sends the resulting table state, which the other side adopts so the two can never drift apart.
 */
public final class OnlineSession {
    public interface Listener {
        void onStatus(String text);
        void onMatched(int me, long seed, int breaker, String opponentName);
        void onMove(int n, Map<String, Object> move);
        void onState(int n, Map<String, Object> state);
        void onAim(double angle, double cx, double cy);
        void onOpponentLeft();
        void onError(String text);
    }

    private static final long STALE_MS = 20_000;

    private final Backend b;
    private final Listener l;
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final Random rnd = new Random();
    private volatile boolean searching, closed;
    private volatile String room;
    private volatile int me = -1;
    private volatile boolean matched;
    private Closeable stream;
    private final Set<String> seen = java.util.Collections.synchronizedSet(new HashSet<>());
    private String myName = "玩家";

    public OnlineSession(Backend backend, Listener listener) {
        this.b = backend;
        this.l = listener;
    }

    public static String nameFor(String uid) {
        if (uid == null || uid.length() < 4) return "玩家";
        return "玩家" + uid.substring(uid.length() - 4).toUpperCase();
    }

    public String myName() { return myName; }

    // ------------------------------------------------------------------ matchmaking

    public void search() {
        searching = true;
        net.execute(() -> {
            try {
                if (b.uid() == null) {
                    l.onStatus("正在连接服务器…");
                    b.signIn();
                }
                myName = nameFor(b.uid());
                l.onStatus("正在寻找对手…");
                matchLoop();
            } catch (Exception e) {
                if (!closed) l.onError("连接失败：" + e.getMessage());
            }
        });
    }

    private void matchLoop() throws Exception {
        while (searching && !closed) {
            Backend.Tagged t = b.getTagged("lobby/waiting");
            Map<String, Object> w = Json.obj(t.value);
            long now = b.serverNow();
            boolean empty = w == null || b.uid().equals(Json.str(w.get("uid")))
                    || now - (long) Json.num(w.get("t"), 0) > STALE_MS;
            if (empty) {
                String id = newRoomId();
                long seed = rnd.nextInt(Integer.MAX_VALUE);
                int breaker = rnd.nextInt(2);
                b.put("rooms/" + id, Json.map("host", Json.map("uid", b.uid(), "name", myName),
                        "seed", (double) seed, "breaker", (double) breaker, "created", Backend.SERVER_TIME));
                if (b.putIf("lobby/waiting", Json.map("uid", b.uid(), "room", id, "t", Backend.SERVER_TIME), t.etag)) {
                    hostWait(id);
                    return;
                }
                b.delete("rooms/" + id);
            } else {
                String id = Json.str(w.get("room"));
                if (id == null) continue;
                if (b.putIf("lobby/waiting", null, t.etag)) {
                    Map<String, Object> r = Json.obj(b.get("rooms/" + id));
                    if (r == null || r.get("host") == null) continue;
                    b.put("rooms/" + id + "/guest", Json.map("uid", b.uid(), "name", myName));
                    Map<String, Object> host = Json.obj(r.get("host"));
                    String opp = host != null && Json.str(host.get("name")) != null ? Json.str(host.get("name")) : "对手";
                    startRoom(id, 1, (long) Json.num(r.get("seed"), 1), (int) Json.num(r.get("breaker"), 0), opp);
                    return;
                }
            }
            Thread.sleep(200 + rnd.nextInt(300));
        }
    }

    /** We hold the lobby slot: keep it fresh until a guest shows up. */
    private void hostWait(String id) throws Exception {
        long lostSince = 0;
        while (searching && !closed) {
            Map<String, Object> r = Json.obj(b.get("rooms/" + id));
            Map<String, Object> guest = r == null ? null : Json.obj(r.get("guest"));
            if (guest != null) {
                String opp = Json.str(guest.get("name"));
                startRoom(id, 0, (long) Json.num(r.get("seed"), 1), (int) Json.num(r.get("breaker"), 0),
                        opp != null ? opp : "对手");
                return;
            }
            Backend.Tagged t = b.getTagged("lobby/waiting");
            Map<String, Object> w = Json.obj(t.value);
            if (w != null && b.uid().equals(Json.str(w.get("uid"))) && id.equals(Json.str(w.get("room")))) {
                b.putIf("lobby/waiting", Json.map("uid", b.uid(), "room", id, "t", Backend.SERVER_TIME), t.etag);
                lostSince = 0;
            } else {
                // Someone took our slot: they should join any moment. If not, start over.
                if (lostSince == 0) lostSince = System.currentTimeMillis();
                else if (System.currentTimeMillis() - lostSince > 10_000) {
                    b.delete("rooms/" + id);
                    matchLoop();
                    return;
                }
            }
            for (int i = 0; i < 10 && searching && !closed; i++) Thread.sleep(300);
        }
        // Cancelled: give the slot back if it is still ours.
        Backend.Tagged t = b.getTagged("lobby/waiting");
        Map<String, Object> w = Json.obj(t.value);
        if (w != null && b.uid().equals(Json.str(w.get("uid")))) b.putIf("lobby/waiting", null, t.etag);
        b.delete("rooms/" + id);
    }

    private String newRoomId() {
        String chars = "abcdefghijkmnpqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(rnd.nextInt(chars.length())));
        return sb.toString();
    }

    public void cancelSearch() {
        searching = false;
    }

    // ------------------------------------------------------------------ room

    private void startRoom(String id, int me, long seed, int breaker, String opponent) {
        searching = false;
        this.room = id;
        this.me = me;
        matched = true;
        l.onMatched(me, seed, breaker, opponent);
        stream = b.listen("rooms/" + id, new Backend.Listener() {
            @Override public void onEvent(String path, Object data) { dispatch(path, data); }
            @Override public void onError(Exception e) { /* reconnects by itself */ }
        });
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
        if (parts.length == 1 && (top.equals("moves") || top.equals("states") || top.equals("left"))) {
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
        net.execute(() -> retry(() -> b.put("rooms/" + id + "/moves/m" + n, move)));
    }

    public void sendState(int n, Map<String, Object> state) {
        if (closed) return;
        state.put("by", (double) me);
        final String id = room;
        seen.add("s" + n);
        net.execute(() -> retry(() -> b.put("rooms/" + id + "/states/s" + n, state)));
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

    /** Leaves the room (counts as a forfeit if the game is still on) and stops everything. */
    public void close(boolean forfeit) {
        closed = true;
        searching = false;
        final String id = room;
        if (stream != null) {
            try { stream.close(); } catch (Exception ignored) { }
        }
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
