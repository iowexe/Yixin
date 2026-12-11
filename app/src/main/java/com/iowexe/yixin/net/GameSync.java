package com.iowexe.yixin.net;

import com.iowexe.yixin.game.Game;
import com.iowexe.yixin.game.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Converts the table between the local view (player 0 is always you) and the shared one
 * (player 0 is the host, 1 the guest).
 */
public final class GameSync {
    private GameSync() {}

    private static int toShared(int local, int me) { return local < 0 ? local : (local == 0 ? me : 1 - me); }
    private static int toLocal(int shared, int me) { return shared < 0 ? shared : (shared == me ? 0 : 1); }

    public static Map<String, Object> state(Game g, int me) {
        List<Object> balls = new ArrayList<>();
        for (int i = 0; i < World.N; i++) {
            balls.add(g.w.on[i] ? 1.0 : 0.0);
            balls.add(g.w.x[i]);
            balls.add(g.w.y[i]);
        }
        return Json.map(
                "balls", balls,
                "g0", (double) g.group[toLocal(0, me)],
                "g1", (double) g.group[toLocal(1, me)],
                "cur", (double) toShared(g.current, me),
                "brk", g.breakShot,
                "bih", g.ballInHand,
                "kit", g.kitchen,
                "win", (double) toShared(g.winner, me));
    }

    public static void apply(Game g, Map<String, Object> s, int me) {
        List<?> balls = s.get("balls") instanceof List ? (List<?>) s.get("balls") : null;
        if (balls != null && balls.size() >= World.N * 3) {
            for (int i = 0; i < World.N; i++) {
                g.w.on[i] = Json.num(balls.get(i * 3), 0) > 0.5;
                g.w.x[i] = Json.num(balls.get(i * 3 + 1), g.w.x[i]);
                g.w.y[i] = Json.num(balls.get(i * 3 + 2), g.w.y[i]);
                g.w.vx[i] = g.w.vy[i] = 0;
            }
        }
        g.w.wx = g.w.wy = 0;
        g.group[toLocal(0, me)] = (int) Json.num(s.get("g0"), 0);
        g.group[toLocal(1, me)] = (int) Json.num(s.get("g1"), 0);
        g.current = toLocal((int) Json.num(s.get("cur"), 0), me);
        g.breakShot = Json.bool(s.get("brk"));
        g.ballInHand = Json.bool(s.get("bih"));
        g.kitchen = Json.bool(s.get("kit"));
        g.winner = toLocal((int) Json.num(s.get("win"), -1), me);
        g.w.resetEvents();
    }

    public static Map<String, Object> move(double angle, double power, double spinX, double spinY,
                                           double cx, double cy, int called) {
        return Json.map("a", angle, "p", power, "sx", spinX, "sy", spinY, "cx", cx, "cy", cy, "call", (double) called);
    }

    /** What the shooter achieved on the shot just played (see Game.lastShot). */
    public static int[] shotStats(Game g, int shooterLocal) {
        return g.lastShot.clone();
    }

    /** Own-group balls still on the table for a seat (shared index). */
    public static int left(Game g, int seat, int me) {
        int local = toLocal(seat, me);
        int grp = g.group[local];
        if (grp == 0) return 7;
        return g.remaining(grp);
    }

    public static void putStats(Map<String, Object> state, int[] shot) {
        List<Object> l = new ArrayList<>();
        for (int v : shot) l.add((double) v);
        state.put("st", l);
    }

    public static int[] readStats(Map<String, Object> state) {
        int[] out = new int[4];
        Object o = state.get("st");
        if (o instanceof List) {
            List<?> l = (List<?>) o;
            for (int i = 0; i < 4 && i < l.size(); i++) out[i] = Math.max(0, Math.min(15, (int) Json.num(l.get(i), 0)));
        }
        return out;
    }

    /** Whether two table states match (positions to a hundredth of a millimetre). */
    public static boolean sameTable(Map<String, Object> a, Map<String, Object> b) {
        Object la = a.get("balls"), lb = b.get("balls");
        if (!(la instanceof List) || !(lb instanceof List)) return false;
        List<?> x = (List<?>) la, y = (List<?>) lb;
        if (x.size() != y.size()) return false;
        for (int i = 0; i < x.size(); i++) {
            if (Math.abs(Json.num(x.get(i), 0) - Json.num(y.get(i), 0)) > 0.01) return false;
        }
        for (String k : new String[]{"g0", "g1", "cur", "brk", "bih", "kit", "win"}) {
            if (!String.valueOf(a.get(k)).equals(String.valueOf(b.get(k)))) return false;
        }
        return true;
    }

    public static Map<String, Object> timeoutMove() {
        return Json.map("timeout", true);
    }
}
