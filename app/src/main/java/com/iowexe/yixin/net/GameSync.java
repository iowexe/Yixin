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

    public static Map<String, Object> timeoutMove() {
        return Json.map("timeout", true);
    }
}
